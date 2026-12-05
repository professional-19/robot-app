package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.example.ui.theme.SyntaxBuiltin
import com.example.ui.theme.SyntaxComment
import com.example.ui.theme.SyntaxDecorator
import com.example.ui.theme.SyntaxKeyword
import com.example.ui.theme.SyntaxNumber
import com.example.ui.theme.SyntaxSearchMatch
import com.example.ui.theme.SyntaxString
import com.example.ui.theme.TerminalStdout

class PythonSyntaxTransformation(
  private val searchQuery: String = "",
  private val baseTextColor: Color = TerminalStdout
) : VisualTransformation {

  override fun filter(text: AnnotatedString): TransformedText {
    val code = text.text
    val builder = AnnotatedString.Builder(code)
    builder.addStyle(SpanStyle(color = baseTextColor), 0, code.length)

    if (code.isNotEmpty()) {
      highlightPython(code, builder)
      if (searchQuery.isNotBlank()) {
        highlightSearchMatches(code, searchQuery, builder)
      }
    }

    return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
  }

  private fun highlightPython(code: String, builder: AnnotatedString.Builder) {
    // 1. Keywords
    for (match in KEYWORD_REGEX.findAll(code)) {
      builder.addStyle(
        SpanStyle(color = SyntaxKeyword, fontWeight = FontWeight.SemiBold),
        match.range.first,
        match.range.last + 1
      )
    }
    // 2. Built-ins
    for (match in BUILTIN_REGEX.findAll(code)) {
      builder.addStyle(
        SpanStyle(color = SyntaxBuiltin),
        match.range.first,
        match.range.last + 1
      )
    }
    // 3. Numbers
    for (match in NUMBER_REGEX.findAll(code)) {
      builder.addStyle(
        SpanStyle(color = SyntaxNumber),
        match.range.first,
        match.range.last + 1
      )
    }
    // 4. Decorators
    for (match in DECORATOR_REGEX.findAll(code)) {
      builder.addStyle(
        SpanStyle(color = SyntaxDecorator),
        match.range.first,
        match.range.last + 1
      )
    }
    // 5. Strings (single, double, triple)
    for (match in STRING_REGEX.findAll(code)) {
      builder.addStyle(
        SpanStyle(color = SyntaxString),
        match.range.first,
        match.range.last + 1
      )
    }
    // 6. Comments (last so comments override inner tokens)
    for (match in COMMENT_REGEX.findAll(code)) {
      builder.addStyle(
        SpanStyle(color = SyntaxComment),
        match.range.first,
        match.range.last + 1
      )
    }
  }

  private fun highlightSearchMatches(
    code: String,
    query: String,
    builder: AnnotatedString.Builder
  ) {
    var startIndex = 0
    while (startIndex < code.length) {
      val idx = code.indexOf(query, startIndex = startIndex, ignoreCase = true)
      if (idx < 0) break
      builder.addStyle(
        SpanStyle(
          background = SyntaxSearchMatch.copy(alpha = 0.42f),
          color = Color.White,
          fontWeight = FontWeight.Bold
        ),
        idx,
        idx + query.length
      )
      startIndex = idx + query.length.coerceAtLeast(1)
    }
  }

  companion object {
    private val KEYWORD_REGEX = Regex(
      """\b(False|None|True|and|as|assert|async|await|break|class|continue|def|del|elif|else|except|finally|for|from|global|if|import|in|is|lambda|nonlocal|not|or|pass|raise|return|try|while|with|yield)\b"""
    )
    private val BUILTIN_REGEX = Regex(
      """\b(print|len|range|open|str|int|float|bool|dict|list|set|tuple|enumerate|zip|map|filter|sum|min|max|abs|round|sorted|isinstance|type|input|json|os|sys|time|datetime|requests)\b"""
    )
    private val NUMBER_REGEX = Regex("""\b\d+(\.\d+)?\b""")
    private val DECORATOR_REGEX = Regex("""@[A-Za-z_][A-Za-z0-9_.]*""")
    private val STRING_REGEX = Regex("""(\"\"\"[\s\S]*?\"\"\"|'''[\s\S]*?'''|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*')""")
    private val COMMENT_REGEX = Regex("""#[^\n]*""")
  }
}
