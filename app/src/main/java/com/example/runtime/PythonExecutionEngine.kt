package com.example.runtime

import android.content.Context
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import org.json.JSONArray

interface BotOutputCallback {
  fun onStdout(text: String)
  fun onStderr(text: String)
}

interface PythonExecutionEngine {
  fun ensureInitialized()
  fun getPythonVersion(): String
  fun executeBot(
    executionId: String,
    botId: String,
    botDir: File,
    entryPoint: String,
    settingsJson: String,
    extraPackagesDir: File,
    callback: BotOutputCallback
  ): Int

  fun executeSnippet(
    code: String,
    extraPackagesDir: File,
    callback: BotOutputCallback
  ): Int

  fun executeScriptFile(
    scriptFile: File,
    argsJson: String = "[]",
    workingDir: File = scriptFile.parentFile ?: File("."),
    extraPackagesDir: File,
    callback: BotOutputCallback
  ): Int = executeBot(
    executionId = "script_${System.currentTimeMillis()}",
    botId = workingDir.name,
    botDir = workingDir,
    entryPoint = scriptFile.name,
    settingsJson = "{}",
    extraPackagesDir = extraPackagesDir,
    callback = callback
  )

  fun executeModule(
    moduleName: String,
    argsJson: String = "[]",
    workingDir: File,
    extraPackagesDir: File,
    callback: BotOutputCallback
  ): Int {
    callback.onStderr("Module execution ($moduleName) is not supported in this engine.\n")
    return 1
  }

  fun stopExecution(executionId: String): Boolean
  fun listInstalledPackagesJson(extraPackagesDir: File): String
  fun checkEnvironmentConflictsJson(extraPackagesDir: File): String
  fun getSysPathsJson(extraPackagesDir: File): String
}

/**
 * Real Chaquopy CPython 3.11 execution engine.
 *
 * Uses reflection to bind `com.chaquo.python.*` so the Kotlin sources compile cleanly
 * in both full Gradle/Android Studio builds (where the Chaquopy Gradle plugin packages
 * CPython 3.11 + `bot_runner.py` + native libs) and lightweight on-device IDEs like
 * CodeAssist that skip Gradle plugins.
 */
class ChaquopyPythonEngine(private val context: Context) : PythonExecutionEngine {

  private val initLock = Any()

  @Volatile
  private var initialized = false

  @Volatile
  private var initializationError: Throwable? = null

  private var pythonClass: Class<*>? = null
  private var pyObjectClass: Class<*>? = null
  private var getInstanceMethod: Method? = null
  private var getModuleMethod: Method? = null
  private var callAttrMethod: Method? = null
  private var toIntMethod: Method? = null
  private var toBooleanMethod: Method? = null

  override fun ensureInitialized() {
    synchronized(initLock) {
      if (initialized || initializationError != null) return
      try {
        val pyCls = Class.forName("com.chaquo.python.Python")
        val platformCls = Class.forName("com.chaquo.python.Python\$Platform")
        val androidPlatformCls = Class.forName("com.chaquo.python.android.AndroidPlatform")
        val pyObjCls = Class.forName("com.chaquo.python.PyObject")

        val isStarted = pyCls.getMethod("isStarted").invoke(null) as? Boolean ?: false
        if (!isStarted) {
          val platform = androidPlatformCls
            .getConstructor(Context::class.java)
            .newInstance(context.applicationContext)
          pyCls.getMethod("start", platformCls).invoke(null, platform)
        }

        pythonClass = pyCls
        pyObjectClass = pyObjCls
        getInstanceMethod = pyCls.getMethod("getInstance")
        getModuleMethod = pyCls.getMethod("getModule", String::class.java)
        callAttrMethod = pyObjCls.getMethod("callAttr", String::class.java, Array<Any>::class.java)
        toIntMethod = pyObjCls.getMethod("toInt")
        toBooleanMethod = pyObjCls.getMethod("toBoolean")
        initialized = true
      } catch (t: Throwable) {
        val cause = (t as? InvocationTargetException)?.targetException ?: t
        initializationError = cause
      }
    }
  }

  private fun runtimeUnavailableMessage(): String {
    val err = initializationError
    val detail = err?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "Chaquopy classes not packaged"
    return "Chaquopy Python 3.11 runtime is not packaged in this APK ($detail). " +
      "CodeAssist skips the Chaquopy Gradle plugin; build/export the APK with Android Studio or Gradle to bundle CPython 3.11.\n"
  }

  private fun callRunnerAttr(attr: String, vararg args: Any): Any {
    ensureInitialized()
    if (!initialized) {
      throw IllegalStateException(runtimeUnavailableMessage(), initializationError)
    }
    val pyInstance = getInstanceMethod!!.invoke(null)
    val runnerMod = getModuleMethod!!.invoke(pyInstance, "bot_runner")
    val packedArgs: Array<Any?> = Array(args.size) { idx -> args[idx] }
    return try {
      callAttrMethod!!.invoke(runnerMod, attr, packedArgs)
        ?: throw IllegalStateException("bot_runner.$attr returned null")
    } catch (e: InvocationTargetException) {
      throw e.targetException ?: e
    }
  }

  private fun pyToInt(pyObj: Any): Int = toIntMethod!!.invoke(pyObj) as Int

  private fun pyToBoolean(pyObj: Any): Boolean = toBooleanMethod!!.invoke(pyObj) as Boolean

  override fun getPythonVersion(): String {
    ensureInitialized()
    if (!initialized) {
      return "3.11 (Chaquopy غير مدمج في بناء CodeAssist)"
    }
    return runCatching {
      callRunnerAttr("get_python_version").toString()
    }.getOrElse { "3.11" }
  }

  override fun executeBot(
    executionId: String,
    botId: String,
    botDir: File,
    entryPoint: String,
    settingsJson: String,
    extraPackagesDir: File,
    callback: BotOutputCallback
  ): Int {
    return try {
      val res = callRunnerAttr(
        "execute_bot",
        executionId,
        botId,
        botDir.absolutePath,
        entryPoint,
        settingsJson,
        extraPackagesDir.absolutePath,
        callback
      )
      pyToInt(res)
    } catch (t: Throwable) {
      callback.onStderr(
        if (!initialized) runtimeUnavailableMessage()
        else "Python execution error: ${t.message ?: t.javaClass.simpleName}\n"
      )
      1
    }
  }

  override fun executeSnippet(
    code: String,
    extraPackagesDir: File,
    callback: BotOutputCallback
  ): Int {
    return try {
      val res = callRunnerAttr(
        "execute_snippet",
        code,
        extraPackagesDir.absolutePath,
        callback
      )
      pyToInt(res)
    } catch (t: Throwable) {
      callback.onStderr(
        if (!initialized) runtimeUnavailableMessage()
        else "Python execution error: ${t.message ?: t.javaClass.simpleName}\n"
      )
      1
    }
  }

  override fun executeScriptFile(
    scriptFile: File,
    argsJson: String,
    workingDir: File,
    extraPackagesDir: File,
    callback: BotOutputCallback
  ): Int {
    return try {
      val res = callRunnerAttr(
        "execute_script_file",
        scriptFile.absolutePath,
        argsJson,
        workingDir.absolutePath,
        extraPackagesDir.absolutePath,
        callback
      )
      pyToInt(res)
    } catch (t: Throwable) {
      callback.onStderr(
        if (!initialized) runtimeUnavailableMessage()
        else "Python script error: ${t.message ?: t.javaClass.simpleName}\n"
      )
      1
    }
  }

  override fun executeModule(
    moduleName: String,
    argsJson: String,
    workingDir: File,
    extraPackagesDir: File,
    callback: BotOutputCallback
  ): Int {
    return try {
      val res = callRunnerAttr(
        "execute_module",
        moduleName,
        argsJson,
        workingDir.absolutePath,
        extraPackagesDir.absolutePath,
        callback
      )
      pyToInt(res)
    } catch (t: Throwable) {
      callback.onStderr(
        if (!initialized) runtimeUnavailableMessage()
        else "Python module error: ${t.message ?: t.javaClass.simpleName}\n"
      )
      1
    }
  }

  override fun stopExecution(executionId: String): Boolean {
    return runCatching {
      if (!initialized) return false
      pyToBoolean(callRunnerAttr("stop_execution", executionId))
    }.getOrDefault(false)
  }

  override fun listInstalledPackagesJson(extraPackagesDir: File): String {
    return runCatching {
      if (!initialized) return "[]"
      callRunnerAttr("list_installed_packages", extraPackagesDir.absolutePath).toString()
    }.getOrElse { "[]" }
  }

  override fun checkEnvironmentConflictsJson(extraPackagesDir: File): String {
    return runCatching {
      if (!initialized) return "[]"
      callRunnerAttr("check_environment_conflicts", extraPackagesDir.absolutePath).toString()
    }.getOrElse { "[]" }
  }

  override fun getSysPathsJson(extraPackagesDir: File): String {
    return runCatching {
      if (!initialized) {
        return JSONArray().apply { put(extraPackagesDir.absolutePath) }.toString()
      }
      callRunnerAttr("get_sys_paths", extraPackagesDir.absolutePath).toString()
    }.getOrElse {
      JSONArray().apply { put(extraPackagesDir.absolutePath) }.toString()
    }
  }
}
