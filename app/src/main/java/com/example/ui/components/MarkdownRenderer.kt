package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import com.example.R

object MarkdownRenderer {

    private sealed class Block {
        data class TextBlock(val text: String) : Block()
        data class CodeBlock(val language: String, val code: String) : Block()
        data class MathBlock(val latex: String) : Block()
        data class TableBlock(val rows: List<List<String>>) : Block()
    }

    fun render(
        context: Context,
        container: LinearLayout,
        markdown: String,
        enableMarkdown: Boolean,
        enableCodeHighlight: Boolean,
        fontScale: Float
    ) {
        container.removeAllViews()
        if (!enableMarkdown) {
            val tv = createSelectableTextView(context, fontScale).apply {
                text = markdown
            }
            container.addView(tv)
            return
        }

        val blocks = parseBlocks(markdown)
        for (block in blocks) {
            when (block) {
                is Block.CodeBlock -> container.addView(
                    buildCodeBlockView(context, block.language, block.code, enableCodeHighlight, fontScale)
                )
                is Block.MathBlock -> container.addView(
                    buildMathBlockView(context, block.latex, fontScale)
                )
                is Block.TableBlock -> container.addView(
                    buildTableView(context, block.rows, fontScale)
                )
                is Block.TextBlock -> {
                    val trimmed = block.text.trim()
                    if (trimmed.isNotEmpty()) {
                        val tv = createSelectableTextView(context, fontScale).apply {
                            text = formatInlineAndHeadings(trimmed)
                        }
                        container.addView(tv)
                    }
                }
            }
        }
    }

    private fun createSelectableTextView(context: Context, fontScale: Float): TextView {
        return TextView(context).apply {
            setTextColor(context.getColor(R.color.veax_text_primary))
            textSize = 15f * fontScale
            setLineSpacing(4f, 1.15f)
            setTextIsSelectable(true)
            setPadding(0, 4, 0, 4)
        }
    }

    private fun parseBlocks(raw: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val lines = raw.replace("\r\n", "\n").split("\n")
        val textBuffer = StringBuilder()
        var i = 0

        fun flushText() {
            if (textBuffer.isNotEmpty()) {
                blocks.add(Block.TextBlock(textBuffer.toString()))
                textBuffer.clear()
            }
        }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            // Fenced code block
            if (trimmed.startsWith("```")) {
                flushText()
                val lang = trimmed.removePrefix("```").trim()
                val codeSb = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    if (codeSb.isNotEmpty()) codeSb.append("\n")
                    codeSb.append(lines[i])
                    i++
                }
                blocks.add(Block.CodeBlock(lang, codeSb.toString()))
                i++
                continue
            }

            // Display LaTeX block $$ ... $$
            if (trimmed.startsWith("$$")) {
                flushText()
                if (trimmed.endsWith("$$") && trimmed.length > 4) {
                    blocks.add(Block.MathBlock(trimmed.removePrefix("$$").removeSuffix("$$").trim()))
                    i++
                    continue
                }
                val mathSb = StringBuilder(trimmed.removePrefix("$$"))
                i++
                while (i < lines.size && !lines[i].trim().endsWith("$$")) {
                    mathSb.append("\n").append(lines[i])
                    i++
                }
                if (i < lines.size) {
                    mathSb.append("\n").append(lines[i].trim().removeSuffix("$$"))
                    i++
                }
                blocks.add(Block.MathBlock(mathSb.toString().trim()))
                continue
            }

            // Markdown table detection
            if (trimmed.startsWith("|") && trimmed.endsWith("|") &&
                i + 1 < lines.size && isTableSeparator(lines[i + 1])
            ) {
                flushText()
                val rows = mutableListOf<List<String>>()
                rows.add(parseTableRow(trimmed))
                i += 2 // skip header + separator
                while (i < lines.size && lines[i].trim().startsWith("|")) {
                    rows.add(parseTableRow(lines[i].trim()))
                    i++
                }
                blocks.add(Block.TableBlock(rows))
                continue
            }

            if (textBuffer.isNotEmpty()) textBuffer.append("\n")
            textBuffer.append(line)
            i++
        }
        flushText()
        return blocks
    }

    private fun isTableSeparator(line: String): Boolean {
        val t = line.trim()
        return t.startsWith("|") && t.contains("---")
    }

    private fun parseTableRow(line: String): List<String> {
        return line.trim()
            .removePrefix("|")
            .removeSuffix("|")
            .split("|")
            .map { it.trim() }
    }

    private fun buildCodeBlockView(
        context: Context,
        language: String,
        code: String,
        highlight: Boolean,
        fontScale: Float
    ): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_glass_card)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(0, 10, 0, 10)
            layoutParams = lp
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1B1246"))
            setPadding(24, 14, 16, 14)
        }

        val langView = TextView(context).apply {
            text = language.ifBlank { "code" }.uppercase()
            setTextColor(context.getColor(R.color.veax_cyan_accent))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val toggleBtn = TextView(context).apply {
            text = "Collapse"
            setTextColor(context.getColor(R.color.veax_text_secondary))
            textSize = 11f
            setPadding(16, 6, 16, 6)
        }

        val copyBtn = TextView(context).apply {
            text = "Copy"
            setTextColor(context.getColor(R.color.veax_green_accent))
            textSize = 11f
            setPadding(16, 6, 16, 6)
            setOnClickListener {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("code", code))
                Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
            }
        }

        header.addView(langView)
        header.addView(toggleBtn)
        header.addView(copyBtn)

        val hScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = true
            setPadding(22, 18, 22, 18)
        }

        val codeTv = TextView(context).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12.5f * fontScale
            setTextColor(Color.parseColor("#E6E1FF"))
            setTextIsSelectable(true)
            text = if (highlight) highlightCode(code) else code
        }
        hScroll.addView(codeTv)

        var expanded = true
        toggleBtn.setOnClickListener {
            expanded = !expanded
            hScroll.visibility = if (expanded) View.VISIBLE else View.GONE
            toggleBtn.text = if (expanded) "Collapse" else "Expand"
        }

        wrapper.addView(header)
        wrapper.addView(hScroll)
        return wrapper
    }

    private fun highlightCode(code: String): SpannableStringBuilder {
        val sb = SpannableStringBuilder(code)
        val keywordColor = Color.parseColor("#C792EA")
        val stringColor = Color.parseColor("#00E676")
        val commentColor = Color.parseColor("#6D6892")
        val numberColor = Color.parseColor("#00D9FF")

        val kwRegex = Regex("\\b(fun|val|var|class|object|interface|return|if|else|when|for|while|import|package|def|async|await|const|let|function|public|private|override|suspend|true|false|null|None|SELECT|FROM|WHERE)\\b")
        for (m in kwRegex.findAll(code)) {
            sb.setSpan(ForegroundColorSpan(keywordColor), m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val numRegex = Regex("\\b\\d+(\\.\\d+)?\\b")
        for (m in numRegex.findAll(code)) {
            sb.setSpan(ForegroundColorSpan(numberColor), m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val strRegex = Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'")
        for (m in strRegex.findAll(code)) {
            sb.setSpan(ForegroundColorSpan(stringColor), m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val commentRegex = Regex("(//.*$|#.*$|/\\*[\\s\\S]*?\\*/)", RegexOption.MULTILINE)
        for (m in commentRegex.findAll(code)) {
            sb.setSpan(ForegroundColorSpan(commentColor), m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    private fun buildMathBlockView(context: Context, latex: String, fontScale: Float): View {
        return TextView(context).apply {
            text = convertLatexToReadable(latex)
            setTextColor(context.getColor(R.color.veax_cyan_accent))
            textSize = 15.5f * fontScale
            typeface = Typeface.SERIF
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_glass_card)
            setPadding(24, 20, 24, 20)
            setTextIsSelectable(true)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(0, 8, 0, 8)
            layoutParams = lp
        }
    }

    private fun buildTableView(context: Context, rows: List<List<String>>, fontScale: Float): View {
        val scroll = HorizontalScrollView(context).apply {
            setBackgroundResource(R.drawable.bg_glass_card)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(0, 8, 0, 8)
            layoutParams = lp
        }
        val table = TableLayout(context).apply {
            setPadding(12, 12, 12, 12)
        }
        rows.forEachIndexed { rIdx, cols ->
            val tr = TableRow(context)
            cols.forEach { cell ->
                val tv = TextView(context).apply {
                    text = cell
                    setPadding(18, 12, 18, 12)
                    textSize = 13f * fontScale
                    setTextIsSelectable(true)
                    if (rIdx == 0) {
                        setTextColor(context.getColor(R.color.veax_cyan_accent))
                        setTypeface(null, Typeface.BOLD)
                    } else {
                        setTextColor(context.getColor(R.color.veax_text_primary))
                    }
                }
                tr.addView(tv)
            }
            table.addView(tr)
        }
        scroll.addView(table)
        return scroll
    }

    private fun formatInlineAndHeadings(raw: String): SpannableStringBuilder {
        val processedLines = raw.split("\n").map { line ->
            val t = line.trimStart()
            when {
                t.startsWith("### ") -> t.removePrefix("### ")
                t.startsWith("## ") -> t.removePrefix("## ")
                t.startsWith("# ") -> t.removePrefix("# ")
                t.startsWith("- ") -> "• " + t.removePrefix("- ")
                t.startsWith("* ") -> "• " + t.removePrefix("* ")
                else -> line
            }
        }
        val joined = convertLatexInline(processedLines.joinToString("\n"))
        val sb = SpannableStringBuilder()

        // Simple inline parser for **bold** and `code`
        var idx = 0
        while (idx < joined.length) {
            if (joined.startsWith("**", idx)) {
                val end = joined.indexOf("**", idx + 2)
                if (end > idx + 2) {
                    val startSpan = sb.length
                    sb.append(joined.substring(idx + 2, end))
                    sb.setSpan(StyleSpan(Typeface.BOLD), startSpan, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    idx = end + 2
                    continue
                }
            }
            if (joined[idx] == '`') {
                val end = joined.indexOf('`', idx + 1)
                if (end > idx + 1) {
                    val startSpan = sb.length
                    sb.append(joined.substring(idx + 1, end))
                    sb.setSpan(TypefaceSpan("monospace"), startSpan, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(BackgroundColorSpan(Color.parseColor("#2A1B5E")), startSpan, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(Color.parseColor("#00D9FF")), startSpan, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    idx = end + 1
                    continue
                }
            }
            sb.append(joined[idx])
            idx++
        }
        return sb
    }

    private fun convertLatexInline(text: String): String {
        val inlineRegex = Regex("\\$([^$\\n]+)\\$|\\\\\\((.*?)\\\\\\)")
        return inlineRegex.replace(text) { m ->
            val expr = m.groupValues[1].ifEmpty { m.groupValues[2] }
            convertLatexToReadable(expr)
        }
    }

    private fun convertLatexToReadable(latex: String): String {
        var res = latex
            .replace(Regex("\\\\frac\\{([^}]*)\\}\\{([^}]*)\\}"), "($1)/($2)")
            .replace(Regex("\\\\sqrt\\{([^}]*)\\}"), "√($1)")
            .replace("\\alpha", "α")
            .replace("\\beta", "β")
            .replace("\\gamma", "γ")
            .replace("\\delta", "δ")
            .replace("\\theta", "θ")
            .replace("\\lambda", "λ")
            .replace("\\mu", "μ")
            .replace("\\pi", "π")
            .replace("\\sigma", "σ")
            .replace("\\omega", "ω")
            .replace("\\Delta", "Δ")
            .replace("\\Sigma", "Σ")
            .replace("\\sum", "∑")
            .replace("\\int", "∫")
            .replace("\\infty", "∞")
            .replace("\\approx", "≈")
            .replace("\\neq", "≠")
            .replace("\\le", "≤")
            .replace("\\ge", "≥")
            .replace("\\times", "×")
            .replace("\\cdot", "·")
            .replace("\\pm", "±")
            .replace("\\rightarrow", "→")
            .replace("^2", "²")
            .replace("^3", "³")
        res = res.replace("{", "").replace("}", "")
        return res
    }
}
