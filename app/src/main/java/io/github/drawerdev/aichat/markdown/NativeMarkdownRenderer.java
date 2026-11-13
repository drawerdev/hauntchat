package io.github.drawerdev.aichat.markdown;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.drawerdev.aichat.compat.ClipboardHelper;
import io.github.drawerdev.aichat.security.SecurePrefManager;
import io.github.drawerdev.aichat.ui.IconFactory;
import io.github.drawerdev.aichat.ui.ThemeTokens;
import io.github.drawerdev.aichat.util.I18n;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure Java Markdown renderer for API 9-36.
 * Splits prose and fenced code blocks into separate Views, uses a custom LeadingMarginSpan
 * for blockquotes instead of QuoteSpan, and caches Spannables in a bounded LRU cache.
 */
public final class NativeMarkdownRenderer {
    private static final int CACHE_MAX_ENTRIES = 25;
    private static final int CACHE_MAX_CHARS = 100000;
    private static final String STREAMING_TAG = "streaming_tv";

    private static final SpannableLruCache SPANNABLE_CACHE = new SpannableLruCache();

    private NativeMarkdownRenderer() {}

    public static void clearCache() {
        SPANNABLE_CACHE.clear();
    }

    public static void renderMessageBody(
            final Context context,
            LinearLayout container,
            String markdown,
            boolean isStreaming,
            ThemeTokens theme) {
        renderMessageBody(
                context,
                container,
                markdown,
                isStreaming,
                theme,
                SecurePrefManager.DEFAULT_CHAT_FONT_SIZE_SP);
    }

    public static void renderMessageBody(
            final Context context,
            LinearLayout container,
            String markdown,
            boolean isStreaming,
            ThemeTokens theme,
            int baseFontSp) {
        if (container == null || context == null) {
            return;
        }
        if (theme == null) {
            theme = ThemeTokens.DARK;
        }
        int bodySp = SecurePrefManager.normalizeChatFontSizeSp(baseFontSp);
        String safeMd = markdown == null ? "" : markdown;

        if (isStreaming) {
            if (container.getChildCount() == 1 && STREAMING_TAG.equals(container.getChildAt(0).getTag())) {
                TextView tv = (TextView) container.getChildAt(0);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodySp);
                tv.setTextColor(theme.text);
                tv.setText(safeMd);
                return;
            }
            container.removeAllViews();
            TextView tv = createProseTextView(context, theme, bodySp);
            tv.setTag(STREAMING_TAG);
            tv.setText(safeMd);
            container.addView(tv);
            return;
        }

        container.removeAllViews();
        if (safeMd.length() == 0) {
            return;
        }

        List<Block> blocks = parseBlocks(safeMd);
        for (int i = 0; i < blocks.size(); i++) {
            Block block = blocks.get(i);
            if (block.isCode) {
                View codeCard = createCodeBlockView(context, block.lang, block.content, theme, bodySp);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = i == 0 ? 0 : ThemeTokens.dp(context, 8);
                lp.bottomMargin = (i == blocks.size() - 1) ? 0 : ThemeTokens.dp(context, 8);
                codeCard.setLayoutParams(lp);
                container.addView(codeCard);
            } else {
                TextView tv = createProseTextView(context, theme, bodySp);
                tv.setText(getOrBuildSpannable(context, block.content, theme));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = i == 0 ? 0 : ThemeTokens.dp(context, 4);
                tv.setLayoutParams(lp);
                container.addView(tv);
            }
        }
    }

    public static String toPlainTextForTts(String markdown) {
        if (markdown == null || markdown.length() == 0) {
            return "";
        }
        List<Block> blocks = parseBlocks(markdown);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < blocks.size(); i++) {
            Block block = blocks.get(i);
            if (block.isCode) {
                if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
                    out.append(' ');
                }
                out.append(I18n.tr("Code omitted. ", "コード省略。 "));
            } else {
                String cleaned = stripMarkdownFromProse(block.content);
                if (cleaned.length() > 0) {
                    if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
                        out.append(' ');
                    }
                    out.append(cleaned);
                }
            }
        }
        return collapseWhitespace(out.toString()).trim();
    }

    private static TextView createProseTextView(Context context, ThemeTokens theme, int bodySp) {
        TextView tv = new TextView(context);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodySp);
        tv.setTextColor(theme.text);
        tv.setLineSpacing(ThemeTokens.dp(context, 3), 1.22f);
        return tv;
    }

    private static View createCodeBlockView(
            final Context context,
            String lang,
            final String code,
            final ThemeTokens theme,
            int bodySp) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        ThemeTokens.setBg(card, ThemeTokens.makeRoundedBg(context, theme.codeBg, theme.border, 10, 1));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 6),
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 6));
        ThemeTokens.setBg(header, ThemeTokens.makeTopRoundedBg(context, theme.codeHeaderBg, 10));

        TextView langLabel = new TextView(context);
        String displayLang = (lang == null || lang.trim().length() == 0) ? "code" : lang.trim();
        langLabel.setText(displayLang);
        langLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        langLabel.setTypeface(Typeface.MONOSPACE);
        langLabel.setTextColor(theme.subText);
        langLabel.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        header.addView(langLabel);

        final LinearLayout copyBtn = new LinearLayout(context);
        copyBtn.setOrientation(LinearLayout.HORIZONTAL);
        copyBtn.setGravity(Gravity.CENTER_VERTICAL);
        copyBtn.setPadding(
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 4),
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 4));
        ThemeTokens.setBg(copyBtn, ThemeTokens.makeRoundedBg(context, theme.surfaceAlt, theme.border, 6, 1));

        ImageView copyIcon = IconFactory.createIconView(context, IconFactory.IconType.COPY, 13, theme.text);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                ThemeTokens.dp(context, 13), ThemeTokens.dp(context, 13));
        iconLp.rightMargin = ThemeTokens.dp(context, 4);
        copyIcon.setLayoutParams(iconLp);
        copyBtn.addView(copyIcon);

        final TextView copyText = new TextView(context);
        copyText.setText("Copy");
        copyText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        copyText.setTextColor(theme.text);
        copyBtn.addView(copyText);

        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardHelper.copyText(context, code == null ? "" : code);
                copyText.setText("Copied");
                copyBtn.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        copyText.setText("Copy");
                    }
                }, 1500);
            }
        });
        header.addView(copyBtn);
        card.addView(header);

        View divider = new View(context);
        divider.setBackgroundColor(theme.border);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeTokens.dp(context, 1)));
        card.addView(divider);

        HorizontalScrollView hScroll = new HorizontalScrollView(context);
        hScroll.setHorizontalScrollBarEnabled(true);
        hScroll.setFillViewport(true);
        hScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView codeTv = new TextView(context);
        codeTv.setTypeface(Typeface.MONOSPACE);
        codeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(10, bodySp - 2));
        codeTv.setTextColor(theme.text);
        codeTv.setHorizontallyScrolling(true);
        codeTv.setLineSpacing(ThemeTokens.dp(context, 2), 1.15f);
        codeTv.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 10));
        codeTv.setText(code == null ? "" : code);
        hScroll.addView(codeTv);

        card.addView(hScroll);
        return card;
    }

    private static Spannable getOrBuildSpannable(Context context, String prose, ThemeTokens theme) {
        String key = (theme.isDark ? "D:" : "L:") + prose;
        Spannable cached = SPANNABLE_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Spannable built = buildProseSpannable(context, prose, theme);
        SPANNABLE_CACHE.put(key, built);
        return built;
    }

    private static Spannable buildProseSpannable(Context context, String prose, ThemeTokens theme) {
        SpannableStringBuilder ssb = new SpannableStringBuilder();
        String normalized = prose.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);

        int quoteStripePx = ThemeTokens.dp(context, 3);
        int quoteGapPx = ThemeTokens.dp(context, 10);
        int bulletStepPx = ThemeTokens.dp(context, 14);

        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                ssb.append('\n');
            }
            String line = lines[i];
            int lineStart = ssb.length();

            int headingLevel = countHeadingLevel(line);
            if (headingLevel > 0) {
                String content = line.substring(headingLevel + 1).trim();
                appendInlineMarkdown(ssb, content, theme);
                int lineEnd = ssb.length();
                if (lineEnd > lineStart) {
                    float scale;
                    if (headingLevel == 1) {
                        scale = 1.32f;
                    } else if (headingLevel == 2) {
                        scale = 1.18f;
                    } else if (headingLevel == 3) {
                        scale = 1.08f;
                    } else {
                        scale = 1.04f;
                    }
                    ssb.setSpan(new StyleSpan(Typeface.BOLD), lineStart, lineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new RelativeSizeSpan(scale), lineStart, lineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                continue;
            }

            String trimmedLeft = trimLeadingSpaces(line);
            if (trimmedLeft.startsWith(">")) {
                String content = trimmedLeft.length() > 1 && trimmedLeft.charAt(1) == ' '
                        ? trimmedLeft.substring(2)
                        : trimmedLeft.substring(1);
                appendInlineMarkdown(ssb, content, theme);
                int lineEnd = ssb.length();
                if (lineEnd == lineStart) {
                    ssb.append(' ');
                    lineEnd = ssb.length();
                }
                ssb.setSpan(new QuoteBarSpan(theme.quoteBar, quoteStripePx, quoteGapPx),
                        lineStart, lineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new ForegroundColorSpan(theme.subText),
                        lineStart, lineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }

            int leadingSpaces = line.length() - trimmedLeft.length();
            if (trimmedLeft.startsWith("- ") || trimmedLeft.startsWith("* ")) {
                int indentLevel = Math.min(4, leadingSpaces / 2);
                int firstMargin = indentLevel * bulletStepPx + ThemeTokens.dp(context, 4);
                int restMargin = firstMargin + ThemeTokens.dp(context, 12);
                ssb.append("• ");
                appendInlineMarkdown(ssb, trimmedLeft.substring(2), theme);
                int lineEnd = ssb.length();
                ssb.setSpan(new LeadingMarginSpan.Standard(firstMargin, restMargin),
                        lineStart, lineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }

            int orderedPrefixLen = findOrderedListPrefixLength(trimmedLeft);
            if (orderedPrefixLen > 0) {
                int indentLevel = Math.min(4, leadingSpaces / 2);
                int firstMargin = indentLevel * bulletStepPx + ThemeTokens.dp(context, 4);
                int restMargin = firstMargin + ThemeTokens.dp(context, 16);
                ssb.append(trimmedLeft.substring(0, orderedPrefixLen));
                appendInlineMarkdown(ssb, trimmedLeft.substring(orderedPrefixLen), theme);
                int lineEnd = ssb.length();
                ssb.setSpan(new LeadingMarginSpan.Standard(firstMargin, restMargin),
                        lineStart, lineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }

            if (isHorizontalRule(trimmedLeft)) {
                ssb.append("──────────");
                int lineEnd = ssb.length();
                ssb.setSpan(new ForegroundColorSpan(theme.border),
                        lineStart, lineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }

            appendInlineMarkdown(ssb, line, theme);
        }

        return ssb;
    }

    private static void appendInlineMarkdown(SpannableStringBuilder ssb, String text, ThemeTokens theme) {
        int len = text.length();
        int i = 0;
        while (i < len) {
            char c = text.charAt(i);

            if (c == '\\' && i + 1 < len) {
                ssb.append(text.charAt(i + 1));
                i += 2;
                continue;
            }

            if (c == '`') {
                int close = text.indexOf('`', i + 1);
                if (close > i + 1) {
                    int start = ssb.length();
                    ssb.append(text.substring(i + 1, close));
                    int end = ssb.length();
                    ssb.setSpan(new TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new BackgroundColorSpan(theme.inlineCodeBg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = close + 1;
                    continue;
                }
            }

            if (c == '[') {
                int closeBracket = text.indexOf(']', i + 1);
                if (closeBracket > i + 1 && closeBracket + 1 < len && text.charAt(closeBracket + 1) == '(') {
                    int closeParen = text.indexOf(')', closeBracket + 2);
                    if (closeParen > closeBracket + 1) {
                        String label = text.substring(i + 1, closeBracket);
                        appendInlineMarkdown(ssb, label, theme);
                        i = closeParen + 1;
                        continue;
                    }
                }
            }

            if (c == '*' || c == '_') {
                if (i + 2 < len && text.charAt(i + 1) == c && text.charAt(i + 2) == c) {
                    String delim = text.substring(i, i + 3);
                    int close = findClosingDelimiter(text, i + 3, delim, false);
                    if (close > i + 3) {
                        int start = ssb.length();
                        appendInlineMarkdown(ssb, text.substring(i + 3, close), theme);
                        int end = ssb.length();
                        if (end > start) {
                            ssb.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        i = close + 3;
                        continue;
                    }
                }
                if (i + 1 < len && text.charAt(i + 1) == c) {
                    String delim = text.substring(i, i + 2);
                    int close = findClosingDelimiter(text, i + 2, delim, false);
                    if (close > i + 2) {
                        int start = ssb.length();
                        appendInlineMarkdown(ssb, text.substring(i + 2, close), theme);
                        int end = ssb.length();
                        if (end > start) {
                            ssb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        i = close + 2;
                        continue;
                    }
                }
                boolean checkWordBoundary = (c == '_');
                if (!checkWordBoundary || i == 0 || !isWordChar(text.charAt(i - 1))) {
                    int close = findClosingDelimiter(text, i + 1, String.valueOf(c), checkWordBoundary);
                    if (close > i + 1) {
                        int start = ssb.length();
                        appendInlineMarkdown(ssb, text.substring(i + 1, close), theme);
                        int end = ssb.length();
                        if (end > start) {
                            ssb.setSpan(new StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        i = close + 1;
                        continue;
                    }
                }
            }

            ssb.append(c);
            i++;
        }
    }

    private static int findClosingDelimiter(String text, int fromIndex, String delim, boolean wordBoundaryEnd) {
        int len = text.length();
        int dLen = delim.length();
        int idx = fromIndex;
        while (idx <= len - dLen) {
            if (text.charAt(idx) == '\\') {
                idx += 2;
                continue;
            }
            if (text.charAt(idx) == '`') {
                int codeEnd = text.indexOf('`', idx + 1);
                if (codeEnd > idx) {
                    idx = codeEnd + 1;
                    continue;
                }
            }
            if (text.regionMatches(idx, delim, 0, dLen)) {
                if (idx > fromIndex && text.charAt(idx - 1) != ' ') {
                    if (!wordBoundaryEnd || idx + dLen >= len || !isWordChar(text.charAt(idx + dLen))) {
                        return idx;
                    }
                }
            }
            idx++;
        }
        return -1;
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c);
    }

    private static int countHeadingLevel(String line) {
        int i = 0;
        while (i < line.length() && i < 4 && line.charAt(i) == '#') {
            i++;
        }
        if (i > 0 && i < line.length() && line.charAt(i) == ' ') {
            return i;
        }
        return 0;
    }

    private static int findOrderedListPrefixLength(String trimmed) {
        int i = 0;
        int len = trimmed.length();
        while (i < len && i < 4 && Character.isDigit(trimmed.charAt(i))) {
            i++;
        }
        if (i > 0 && i + 1 < len && trimmed.charAt(i) == '.' && trimmed.charAt(i + 1) == ' ') {
            return i + 2;
        }
        return 0;
    }

    private static boolean isHorizontalRule(String trimmed) {
        if (trimmed.length() < 3) {
            return false;
        }
        char first = trimmed.charAt(0);
        if (first != '-' && first != '*' && first != '_') {
            return false;
        }
        int count = 0;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == first) {
                count++;
            } else if (c != ' ') {
                return false;
            }
        }
        return count >= 3;
    }

    private static String trimLeadingSpaces(String s) {
        int i = 0;
        while (i < s.length() && s.charAt(i) == ' ') {
            i++;
        }
        return i == 0 ? s : s.substring(i);
    }

    private static List<Block> parseBlocks(String markdown) {
        List<Block> result = new ArrayList<Block>();
        String normalized = markdown.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);

        StringBuilder proseBuf = new StringBuilder();
        StringBuilder codeBuf = new StringBuilder();
        boolean inCode = false;
        String codeLang = "";

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = trimLeadingSpaces(line);
            if (!inCode) {
                if (trimmed.startsWith("```")) {
                    flushProse(result, proseBuf);
                    inCode = true;
                    codeLang = trimmed.substring(3).trim();
                    codeBuf.setLength(0);
                } else {
                    if (proseBuf.length() > 0) {
                        proseBuf.append('\n');
                    }
                    proseBuf.append(line);
                }
            } else {
                if (trimmed.startsWith("```")) {
                    result.add(new Block(true, codeLang, codeBuf.toString()));
                    inCode = false;
                    codeLang = "";
                    codeBuf.setLength(0);
                } else {
                    if (codeBuf.length() > 0) {
                        codeBuf.append('\n');
                    }
                    codeBuf.append(line);
                }
            }
        }

        if (inCode) {
            result.add(new Block(true, codeLang, codeBuf.toString()));
        } else {
            flushProse(result, proseBuf);
        }
        return result;
    }

    private static void flushProse(List<Block> out, StringBuilder proseBuf) {
        if (proseBuf.length() == 0) {
            return;
        }
        String text = trimBlankLines(proseBuf.toString());
        if (text.length() > 0) {
            out.add(new Block(false, null, text));
        }
        proseBuf.setLength(0);
    }

    private static String trimBlankLines(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && text.charAt(start) == '\n') {
            start++;
        }
        while (end > start && text.charAt(end - 1) == '\n') {
            end--;
        }
        return text.substring(start, end);
    }

    private static String stripMarkdownFromProse(String prose) {
        String normalized = prose.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String line = trimLeadingSpaces(lines[i]);
            int h = countHeadingLevel(line);
            if (h > 0) {
                line = line.substring(h + 1);
            } else if (line.startsWith(">")) {
                line = line.length() > 1 ? line.substring(1) : "";
            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                line = line.substring(2);
            }
            if (isHorizontalRule(line)) {
                continue;
            }
            String stripped = stripInlineSymbols(line);
            if (stripped.length() > 0) {
                if (out.length() > 0) {
                    out.append(' ');
                }
                out.append(stripped);
            }
        }
        return out.toString();
    }

    private static String stripInlineSymbols(String text) {
        StringBuilder sb = new StringBuilder();
        int len = text.length();
        int i = 0;
        while (i < len) {
            char c = text.charAt(i);
            if (c == '[' ) {
                int closeBracket = text.indexOf(']', i + 1);
                if (closeBracket > i + 1 && closeBracket + 1 < len && text.charAt(closeBracket + 1) == '(') {
                    int closeParen = text.indexOf(')', closeBracket + 2);
                    if (closeParen > closeBracket + 1) {
                        sb.append(stripInlineSymbols(text.substring(i + 1, closeBracket)));
                        i = closeParen + 1;
                        continue;
                    }
                }
            }
            if (c == '`' || c == '*') {
                i++;
                continue;
            }
            if (c == '_') {
                boolean leftWord = i > 0 && isWordChar(text.charAt(i - 1));
                boolean rightWord = i + 1 < len && isWordChar(text.charAt(i + 1));
                if (!(leftWord && rightWord)) {
                    i++;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static String collapseWhitespace(String s) {
        StringBuilder sb = new StringBuilder();
        boolean prevSpace = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\n' || c == '\t') {
                if (!prevSpace) {
                    sb.append(' ');
                    prevSpace = true;
                }
            } else {
                sb.append(c);
                prevSpace = false;
            }
        }
        return sb.toString();
    }

    private static final class Block {
        final boolean isCode;
        final String lang;
        final String content;

        Block(boolean isCode, String lang, String content) {
            this.isCode = isCode;
            this.lang = lang;
            this.content = content;
        }
    }

    /**
     * Custom LeadingMarginSpan to draw a clean vertical quote bar without API 9 QuoteSpan issues.
     */
    private static final class QuoteBarSpan implements LeadingMarginSpan {
        private final int color;
        private final int stripeWidth;
        private final int gapWidth;

        QuoteBarSpan(int color, int stripeWidth, int gapWidth) {
            this.color = color;
            this.stripeWidth = stripeWidth;
            this.gapWidth = gapWidth;
        }

        @Override
        public int getLeadingMargin(boolean first) {
            return stripeWidth + gapWidth;
        }

        @Override
        public void drawLeadingMargin(
                Canvas c,
                Paint p,
                int x,
                int dir,
                int top,
                int baseline,
                int bottom,
                CharSequence text,
                int start,
                int end,
                boolean first,
                Layout layout) {
            Paint.Style oldStyle = p.getStyle();
            int oldColor = p.getColor();
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            int x2 = x + dir * stripeWidth;
            c.drawRect(Math.min(x, x2), top, Math.max(x, x2), bottom, p);
            p.setStyle(oldStyle);
            p.setColor(oldColor);
        }
    }

    /**
     * Thread-safe LRU cache bounded by both entry count (25) and total character count (100,000).
     * Implemented with LinkedHashMap instead of android.util.LruCache (API 12+) for minSdk 9 support.
     */
    private static final class SpannableLruCache {
        private final LinkedHashMap<String, Spannable> map =
                new LinkedHashMap<String, Spannable>(32, 0.75f, true);
        private int totalChars = 0;

        synchronized Spannable get(String key) {
            return map.get(key);
        }

        synchronized void put(String key, Spannable value) {
            if (key == null || value == null) {
                return;
            }
            int len = value.length();
            if (len > CACHE_MAX_CHARS) {
                return;
            }
            Spannable prev = map.put(key, value);
            if (prev != null) {
                totalChars -= prev.length();
            }
            totalChars += len;
            evictIfNeeded();
        }

        synchronized void clear() {
            map.clear();
            totalChars = 0;
        }

        private void evictIfNeeded() {
            Iterator<Map.Entry<String, Spannable>> it = map.entrySet().iterator();
            while ((map.size() > CACHE_MAX_ENTRIES || totalChars > CACHE_MAX_CHARS) && it.hasNext()) {
                Map.Entry<String, Spannable> eldest = it.next();
                if (eldest.getValue() != null) {
                    totalChars -= eldest.getValue().length();
                }
                it.remove();
            }
            if (totalChars < 0) {
                totalChars = 0;
            }
        }
    }
}
