import ctypes
import importlib
import importlib.metadata
import io
import json
import os
import re
import runpy
import sys
import threading
import traceback

_ORIGINAL_STDOUT = sys.stdout
_ORIGINAL_STDERR = sys.stderr
_ORIGINAL_STDIN = sys.stdin
_ROUTES_LOCK = threading.Lock()
_STDOUT_ROUTES = {}
_STDERR_ROUTES = {}
_ACTIVE_EXECUTIONS = {}
_ENV_LOCK = threading.Lock()
_LOADED_NATIVE_LIBS = set()

_NATIVE_PRELOAD_ORDER = [
    "libc++_shared.so",
    "libgfortran.so.3",
    "libopenblas.so",
    "libjpeg_chaquopy.so",
    "libpng16.so",
    "libfreetype.so",
    "libxml2.so",
    "libxslt.so",
    "libexslt.so",
]


class _ThreadStreamRouter(io.TextIOBase):
    def __init__(self, routes_map, fallback_stream, method_name):
        self._routes_map = routes_map
        self._fallback = fallback_stream
        self._method_name = method_name

    def writable(self):
        return True

    def write(self, s):
        if not s:
            return 0
        tid = threading.get_ident()
        with _ROUTES_LOCK:
            cb = self._routes_map.get(tid)
        if cb is not None:
            try:
                getattr(cb, self._method_name)(str(s))
            except Exception:
                pass
            return len(s)
        if self._fallback is not None:
            return self._fallback.write(s)
        return len(s)

    def flush(self):
        if self._fallback is not None:
            try:
                self._fallback.flush()
            except Exception:
                pass


class _SafeNonTtyStdin(io.TextIOBase):
    def readable(self):
        return True

    def readline(self, size=-1):
        return ""

    def read(self, size=-1):
        return ""


def _ensure_routers_installed():
    if not isinstance(sys.stdout, _ThreadStreamRouter):
        sys.stdout = _ThreadStreamRouter(_STDOUT_ROUTES, _ORIGINAL_STDOUT, "onStdout")
    if not isinstance(sys.stderr, _ThreadStreamRouter):
        sys.stderr = _ThreadStreamRouter(_STDERR_ROUTES, _ORIGINAL_STDERR, "onStderr")
    if _ORIGINAL_STDIN is None:
        sys.stdin = _SafeNonTtyStdin()


def _raise_async_exception(thread_id, exc_type):
    res = ctypes.pythonapi.PyThreadState_SetAsyncExc(
        ctypes.c_ulong(thread_id), ctypes.py_object(exc_type)
    )
    if res > 1:
        ctypes.pythonapi.PyThreadState_SetAsyncExc(ctypes.c_ulong(thread_id), None)
        return False
    return res == 1


def stop_execution(execution_id):
    with _ROUTES_LOCK:
        info = _ACTIVE_EXECUTIONS.get(execution_id)
    if not info:
        return False
    info["cancel_event"].set()
    tid = info.get("thread_id")
    if tid:
        try:
            _raise_async_exception(tid, KeyboardInterrupt)
        except Exception:
            pass
    return True


def _collect_native_lib_dirs(gsp_abs):
    dirs = []
    if not gsp_abs or not os.path.isdir(gsp_abs):
        return dirs
    chaquopy_lib = os.path.join(gsp_abs, "chaquopy", "lib")
    if os.path.isdir(chaquopy_lib):
        dirs.append(chaquopy_lib)
    try:
        for entry in sorted(os.listdir(gsp_abs)):
            if entry.endswith(".libs"):
                p = os.path.join(gsp_abs, entry)
                if os.path.isdir(p):
                    dirs.append(p)
    except OSError:
        pass
    return dirs


def _preload_global_native_deps(global_site_packages_dir):
    """Preload bundled C/C++/Fortran shared libraries from global site-packages with RTLD_GLOBAL."""
    if not global_site_packages_dir:
        return
    gsp_abs = os.path.abspath(global_site_packages_dir)
    lib_dirs = _collect_native_lib_dirs(gsp_abs)
    if not lib_dirs:
        return
    rtld_global = getattr(ctypes, "RTLD_GLOBAL", 0)
    candidates = []
    for lib_dir in lib_dirs:
        for name in _NATIVE_PRELOAD_ORDER:
            p = os.path.join(lib_dir, name)
            if os.path.isfile(p) and p not in candidates:
                candidates.append(p)
    for lib_dir in lib_dirs:
        try:
            for fname in sorted(os.listdir(lib_dir)):
                if ".so" in fname:
                    p = os.path.join(lib_dir, fname)
                    if os.path.isfile(p) and p not in candidates:
                        candidates.append(p)
        except OSError:
            pass
    # Two-pass loading resolves transitive DT_NEEDED dependencies regardless of sort order
    for _ in range(2):
        for path in candidates:
            if path in _LOADED_NATIVE_LIBS:
                continue
            try:
                ctypes.CDLL(path, mode=rtld_global)
                _LOADED_NATIVE_LIBS.add(path)
            except OSError:
                pass


def _package_has_native_extensions(pkg_dir):
    if not os.path.isdir(pkg_dir):
        return False
    for _, _, files in os.walk(pkg_dir):
        for f in files:
            if f.endswith(".so"):
                return True
    return False


def _purge_user_modules_outside_stdlib(global_site_packages_dir):
    """Purge uninstalled or pure-Python upgraded modules while preserving live C-extensions."""
    importlib.invalidate_caches()
    if not global_site_packages_dir:
        return
    gsp_abs = os.path.abspath(global_site_packages_dir)
    uninstalled_roots = set()
    to_remove = []
    for mod_name, mod in list(sys.modules.items()):
        mod_file = getattr(mod, "__file__", None) or ""
        if mod_file and os.path.abspath(mod_file).startswith(gsp_abs):
            abs_file = os.path.abspath(mod_file)
            top_pkg = mod_name.split(".")[0]
            if not os.path.exists(abs_file):
                uninstalled_roots.add(top_pkg)
                to_remove.append(mod_name)
            elif not abs_file.endswith(".so"):
                pkg_dir = os.path.join(gsp_abs, top_pkg)
                if not _package_has_native_extensions(pkg_dir):
                    to_remove.append(mod_name)
        else:
            mod_paths = getattr(mod, "__path__", None)
            if mod_paths:
                for mp in list(mod_paths):
                    if os.path.abspath(str(mp)).startswith(gsp_abs) and not os.path.exists(str(mp)):
                        uninstalled_roots.add(mod_name.split(".")[0])
                        to_remove.append(mod_name)
                        break
    if uninstalled_roots:
        for mod_name in list(sys.modules.keys()):
            if mod_name.split(".")[0] in uninstalled_roots:
                to_remove.append(mod_name)
    for mod_name in set(to_remove):
        sys.modules.pop(mod_name, None)


def _prepare_runtime_env(working_dir_abs, gsp_abs, extra_env=None):
    lib_dirs = _collect_native_lib_dirs(gsp_abs)
    prev_ld = os.environ.get("LD_LIBRARY_PATH", "")
    new_ld = os.pathsep.join([p for p in lib_dirs + [prev_ld] if p])
    pythonpath_parts = [p for p in [working_dir_abs, gsp_abs] if p]

    tmp_dir = os.path.join(os.path.dirname(gsp_abs), ".python_tmp") if gsp_abs else "/data/local/tmp"
    mpl_dir = os.path.join(os.path.dirname(gsp_abs), ".mplconfig") if gsp_abs else working_dir_abs
    try:
        os.makedirs(tmp_dir, exist_ok=True)
        os.makedirs(mpl_dir, exist_ok=True)
    except OSError:
        tmp_dir = working_dir_abs
        mpl_dir = working_dir_abs

    env_updates = {
        "HOME": working_dir_abs,
        "TMPDIR": tmp_dir,
        "TEMP": tmp_dir,
        "TMP": tmp_dir,
        "MPLCONFIGDIR": mpl_dir,
        "MPLBACKEND": "Agg",
        "PYTHONIOENCODING": "utf-8",
        "PYTHONUTF8": "1",
        "PYTHONUNBUFFERED": "1",
        "PYTHONPATH": os.pathsep.join(pythonpath_parts),
        "PYTHON_SITE_PACKAGES": gsp_abs,
        "LD_LIBRARY_PATH": new_ld,
    }
    if extra_env:
        env_updates.update(extra_env)

    saved_env = {}
    injected_keys = []
    for k, v in env_updates.items():
        if k in os.environ:
            saved_env[k] = os.environ[k]
        else:
            injected_keys.append(k)
        os.environ[k] = str(v)
    return saved_env, injected_keys


def _restore_runtime_env(saved_env, injected_keys):
    for k, old_v in saved_env.items():
        os.environ[k] = old_v
    for k in injected_keys:
        os.environ.pop(k, None)


def execute_bot(
    execution_id,
    bot_id,
    bot_dir,
    entry_point,
    settings_json,
    global_site_packages_dir,
    callback,
):
    _ensure_routers_installed()
    tid = threading.get_ident()
    cancel_event = threading.Event()

    with _ROUTES_LOCK:
        _STDOUT_ROUTES[tid] = callback
        _STDERR_ROUTES[tid] = callback
        _ACTIVE_EXECUTIONS[execution_id] = {
            "thread_id": tid,
            "cancel_event": cancel_event,
            "bot_id": bot_id,
        }

    settings = {}
    if settings_json:
        try:
            parsed = json.loads(settings_json)
            if isinstance(parsed, dict):
                settings = {str(k): str(v) for k, v in parsed.items()}
        except Exception:
            settings = {}

    entry_path = os.path.abspath(os.path.join(bot_dir, entry_point))
    bot_root_abs = os.path.abspath(bot_dir)

    if not entry_path.startswith(bot_root_abs):
        callback.onStderr("SecurityError: Entry point escapes bot project directory.\n")
        _cleanup_execution(execution_id, tid)
        return 1

    if not os.path.isfile(entry_path):
        callback.onStderr(f"FileNotFoundError: Entry point '{entry_point}' not found.\n")
        _cleanup_execution(execution_id, tid)
        return 1

    def _trace_cancel(frame, event, arg):
        if cancel_event.is_set():
            raise KeyboardInterrupt("Execution stopped.")
        return _trace_cancel

    added_paths = []
    saved_env = {}
    injected_keys = []
    saved_argv = list(sys.argv)
    exit_code = 0

    try:
        _purge_user_modules_outside_stdlib(global_site_packages_dir)
        _preload_global_native_deps(global_site_packages_dir)

        gsp_abs = os.path.abspath(global_site_packages_dir) if global_site_packages_dir else ""
        if gsp_abs and os.path.isdir(gsp_abs):
            if gsp_abs not in sys.path:
                sys.path.insert(0, gsp_abs)
                added_paths.append(gsp_abs)

        if bot_root_abs not in sys.path:
            sys.path.insert(0, bot_root_abs)
            added_paths.append(bot_root_abs)

        extra_env = {
            "BOT_ID": str(bot_id),
            "BOT_DIR": bot_root_abs,
            "BOT_SETTINGS_JSON": json.dumps(settings, ensure_ascii=False),
        }
        extra_env.update(settings)

        with _ENV_LOCK:
            saved_env, injected_keys = _prepare_runtime_env(bot_root_abs, gsp_abs, extra_env)
            os.chdir(bot_root_abs)

        sys.argv = [entry_path]
        sys.settrace(_trace_cancel)
        run_globals = {
            "__name__": "__main__",
            "__file__": entry_path,
            "BOT_SETTINGS": dict(settings),
            "BOT_DIR": bot_root_abs,
            "BOT_ID": str(bot_id),
        }
        runpy.run_path(entry_path, init_globals=run_globals, run_name="__main__")
    except KeyboardInterrupt:
        callback.onStderr("\n[Process interrupted: stopped by user or timeout]\n")
        exit_code = 130
    except SystemExit as e:
        code = e.code
        if code is None or code == 0:
            exit_code = 0
        elif isinstance(code, int):
            exit_code = code
        else:
            callback.onStderr(f"{code}\n")
            exit_code = 1
    except Exception:
        callback.onStderr(traceback.format_exc())
        exit_code = 1
    finally:
        sys.settrace(None)
        sys.argv = saved_argv
        with _ENV_LOCK:
            _restore_runtime_env(saved_env, injected_keys)
        for p in added_paths:
            while p in sys.path:
                sys.path.remove(p)
        _cleanup_execution(execution_id, tid)

    return exit_code


def execute_script_file(
    script_path,
    args_json,
    working_dir,
    global_site_packages_dir,
    callback,
):
    _ensure_routers_installed()
    tid = threading.get_ident()
    with _ROUTES_LOCK:
        _STDOUT_ROUTES[tid] = callback
        _STDERR_ROUTES[tid] = callback

    script_abs = os.path.abspath(script_path)
    work_abs = os.path.abspath(working_dir) if working_dir else os.path.dirname(script_abs)
    gsp_abs = os.path.abspath(global_site_packages_dir) if global_site_packages_dir else ""
    if not os.path.isfile(script_abs):
        callback.onStderr(f"python: can't open file '{script_path}': [Errno 2] No such file or directory\n")
        with _ROUTES_LOCK:
            _STDOUT_ROUTES.pop(tid, None)
            _STDERR_ROUTES.pop(tid, None)
        return 2

    try:
        args_list = json.loads(args_json) if args_json else []
        if not isinstance(args_list, list):
            args_list = []
    except Exception:
        args_list = []

    added_paths = []
    saved_env = {}
    injected_keys = []
    saved_argv = list(sys.argv)
    exit_code = 0

    try:
        _purge_user_modules_outside_stdlib(gsp_abs)
        _preload_global_native_deps(gsp_abs)
        if gsp_abs and os.path.isdir(gsp_abs) and gsp_abs not in sys.path:
            sys.path.insert(0, gsp_abs)
            added_paths.append(gsp_abs)
        if work_abs and work_abs not in sys.path:
            sys.path.insert(0, work_abs)
            added_paths.append(work_abs)

        with _ENV_LOCK:
            saved_env, injected_keys = _prepare_runtime_env(work_abs, gsp_abs)
            if os.path.isdir(work_abs):
                os.chdir(work_abs)

        sys.argv = [script_abs] + [str(a) for a in args_list]
        run_globals = {"__name__": "__main__", "__file__": script_abs}
        runpy.run_path(script_abs, init_globals=run_globals, run_name="__main__")
    except SystemExit as e:
        code = e.code
        if code is None or code == 0:
            exit_code = 0
        elif isinstance(code, int):
            exit_code = code
        else:
            callback.onStderr(f"{code}\n")
            exit_code = 1
    except Exception:
        callback.onStderr(traceback.format_exc())
        exit_code = 1
    finally:
        sys.argv = saved_argv
        with _ENV_LOCK:
            _restore_runtime_env(saved_env, injected_keys)
        for p in added_paths:
            while p in sys.path:
                sys.path.remove(p)
        with _ROUTES_LOCK:
            _STDOUT_ROUTES.pop(tid, None)
            _STDERR_ROUTES.pop(tid, None)
    return exit_code


def execute_module(
    module_name,
    args_json,
    working_dir,
    global_site_packages_dir,
    callback,
):
    _ensure_routers_installed()
    tid = threading.get_ident()
    with _ROUTES_LOCK:
        _STDOUT_ROUTES[tid] = callback
        _STDERR_ROUTES[tid] = callback

    work_abs = os.path.abspath(working_dir) if working_dir else os.getcwd()
    gsp_abs = os.path.abspath(global_site_packages_dir) if global_site_packages_dir else ""
    try:
        args_list = json.loads(args_json) if args_json else []
        if not isinstance(args_list, list):
            args_list = []
    except Exception:
        args_list = []

    added_paths = []
    saved_env = {}
    injected_keys = []
    saved_argv = list(sys.argv)
    exit_code = 0

    try:
        _purge_user_modules_outside_stdlib(gsp_abs)
        _preload_global_native_deps(gsp_abs)
        if gsp_abs and os.path.isdir(gsp_abs) and gsp_abs not in sys.path:
            sys.path.insert(0, gsp_abs)
            added_paths.append(gsp_abs)
        if work_abs and os.path.isdir(work_abs) and work_abs not in sys.path:
            sys.path.insert(0, work_abs)
            added_paths.append(work_abs)

        with _ENV_LOCK:
            saved_env, injected_keys = _prepare_runtime_env(work_abs, gsp_abs)
            if os.path.isdir(work_abs):
                os.chdir(work_abs)

        sys.argv = [module_name] + [str(a) for a in args_list]
        runpy.run_module(module_name, run_name="__main__", alter_sys=True)
    except SystemExit as e:
        code = e.code
        if code is None or code == 0:
            exit_code = 0
        elif isinstance(code, int):
            exit_code = code
        else:
            callback.onStderr(f"{code}\n")
            exit_code = 1
    except Exception:
        callback.onStderr(traceback.format_exc())
        exit_code = 1
    finally:
        sys.argv = saved_argv
        with _ENV_LOCK:
            _restore_runtime_env(saved_env, injected_keys)
        for p in added_paths:
            while p in sys.path:
                sys.path.remove(p)
        with _ROUTES_LOCK:
            _STDOUT_ROUTES.pop(tid, None)
            _STDERR_ROUTES.pop(tid, None)
    return exit_code


def execute_snippet(code, global_site_packages_dir, callback):
    _ensure_routers_installed()
    tid = threading.get_ident()
    with _ROUTES_LOCK:
        _STDOUT_ROUTES[tid] = callback
        _STDERR_ROUTES[tid] = callback

    added = False
    saved_env = {}
    injected_keys = []
    gsp_abs = os.path.abspath(global_site_packages_dir) if global_site_packages_dir else ""
    work_abs = os.path.dirname(gsp_abs) if gsp_abs else os.getcwd()
    try:
        _purge_user_modules_outside_stdlib(gsp_abs)
        _preload_global_native_deps(gsp_abs)
        if gsp_abs and os.path.isdir(gsp_abs) and gsp_abs not in sys.path:
            sys.path.insert(0, gsp_abs)
            added = True
        with _ENV_LOCK:
            saved_env, injected_keys = _prepare_runtime_env(work_abs, gsp_abs)
        ns = {"__name__": "__main__"}
        exec(compile(code, "<terminal>", "exec"), ns)
        return 0
    except SystemExit as e:
        c = e.code
        return 0 if (c is None or c == 0) else (c if isinstance(c, int) else 1)
    except Exception:
        callback.onStderr(traceback.format_exc())
        return 1
    finally:
        with _ENV_LOCK:
            _restore_runtime_env(saved_env, injected_keys)
        if added and gsp_abs in sys.path:
            sys.path.remove(gsp_abs)
        with _ROUTES_LOCK:
            _STDOUT_ROUTES.pop(tid, None)
            _STDERR_ROUTES.pop(tid, None)


def _cleanup_execution(execution_id, tid):
    with _ROUTES_LOCK:
        _STDOUT_ROUTES.pop(tid, None)
        _STDERR_ROUTES.pop(tid, None)
        _ACTIVE_EXECUTIONS.pop(execution_id, None)


def get_python_version():
    return f"{sys.version_info.major}.{sys.version_info.minor}.{sys.version_info.micro}"


def get_sys_paths(global_site_packages_dir=""):
    paths = list(sys.path)
    if global_site_packages_dir:
        gsp = os.path.abspath(global_site_packages_dir)
        if gsp not in paths:
            paths.insert(0, gsp)
    return json.dumps(paths, ensure_ascii=False)


def list_installed_packages(global_site_packages_dir=""):
    added = False
    gsp_abs = os.path.abspath(global_site_packages_dir) if global_site_packages_dir else ""
    if gsp_abs and os.path.isdir(gsp_abs):
        if gsp_abs not in sys.path:
            sys.path.insert(0, gsp_abs)
            added = True
    try:
        importlib.invalidate_caches()
        items = []
        seen = set()
        for dist in importlib.metadata.distributions():
            meta = dist.metadata
            name = (meta.get("Name") or "").strip()
            if not name or name.lower() in seen:
                continue
            seen.add(name.lower())
            version = dist.version or "0.0.0"
            summary = (meta.get("Summary") or "").strip()
            requires = dist.requires or []
            loc = ""
            try:
                located = dist.locate_file("")
                loc = str(located) if located is not None else ""
            except Exception:
                loc = ""
            is_user = bool(gsp_abs and loc and os.path.abspath(loc).startswith(gsp_abs))
            items.append(
                {
                    "name": name,
                    "version": version,
                    "summary": summary,
                    "requires": list(requires),
                    "is_user_installed": is_user,
                    "location": loc,
                }
            )
        items.sort(key=lambda x: x["name"].lower())
        return json.dumps(items, ensure_ascii=False)
    finally:
        if added and gsp_abs in sys.path:
            sys.path.remove(gsp_abs)


def _should_check_marker_on_android(marker):
    m = marker.lower().strip()
    if "extra ==" in m or "extra==" in m:
        return False
    if "win32" in m or "os_name == \"nt\"" in m or "os_name=='nt'" in m:
        return False
    if "darwin" in m or "platform_system == \"darwin\"" in m or "platform_system=='darwin'" in m:
        return False
    if 'python_version < "3.11"' in m or "python_version < '3.11'" in m or 'python_version < "3.10"' in m:
        return False
    return True


def check_environment_conflicts(global_site_packages_dir=""):
    added = False
    gsp_abs = os.path.abspath(global_site_packages_dir) if global_site_packages_dir else ""
    if gsp_abs and os.path.isdir(gsp_abs) and gsp_abs not in sys.path:
        sys.path.insert(0, gsp_abs)
        added = True
    try:
        importlib.invalidate_caches()
        installed = {}
        dists = list(importlib.metadata.distributions())
        for dist in dists:
            name = (dist.metadata.get("Name") or "").strip()
            if name:
                norm = re.sub(r"[-_.]+", "-", name.lower())
                installed[norm] = dist.version or "0.0.0"

        issues = []
        for dist in dists:
            pkg_name = (dist.metadata.get("Name") or "").strip()
            pkg_ver = dist.version or "0.0.0"
            for raw_req in (dist.requires or []):
                req_part = raw_req
                if ";" in raw_req:
                    req_part, marker = raw_req.split(";", 1)
                    if not _should_check_marker_on_android(marker):
                        continue
                dep_name = re.split(r"[<>=!~\[\s]", req_part.strip(), maxsplit=1)[0]
                if not dep_name:
                    continue
                dep_norm = re.sub(r"[-_.]+", "-", dep_name.lower())
                if dep_norm not in installed:
                    issues.append(f"{pkg_name} {pkg_ver} requires {dep_name}, which is not installed.")
        return json.dumps(issues, ensure_ascii=False)
    finally:
        if added and gsp_abs in sys.path:
            sys.path.remove(gsp_abs)
