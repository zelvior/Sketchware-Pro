package pro.sketchware.ai;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.List;

import io.noties.markwon.Markwon;

/**
 * Renders assistant message content as rich, interactive components instead of
 * plain markdown: code blocks with copy buttons, callouts, action buttons,
 * file chips, key-value cards, tables, and dividers — with ordinary markdown
 * paragraphs handled by Markwon in between.
 *
 * <p>Component syntax (documented to the model in {@code AiSettings}):
 * <pre>
 * ```lang ... ```            code block + copy button
 * :::info Title / body / ::: callout (info|warn|success|error)
 * :::buttons / - Label / ::: action buttons (tap = user reply)
 * :::file path / :::         file chip with copy-path
 * :::kv / Key: Value / :::   key-value card
 * | a | b | GFM table        table view
 * ---                        divider
 * </pre>
 */
public final class MessageRenderer {

    public interface Listener {
        /** An action button inside the message was tapped. */
        void onActionButton(@NonNull String label, @NonNull String payload);
    }

    private MessageRenderer() {
    }

    /** Renders {@code content} into {@code container}, replacing existing children. */
    public static void render(@NonNull Markwon markwon, @NonNull LinearLayout container,
                              @NonNull String content, @Nullable Listener listener) {
        container.removeAllViews();
        Context context = container.getContext();
        for (Block block : parse(content)) {
            switch (block.kind) {
                case CODE -> container.addView(buildCodeBlock(context, markwon, block));
                case CALLOUT -> container.addView(buildCallout(context, markwon, block));
                case BUTTONS -> container.addView(buildButtons(context, block, listener));
                case FILE -> container.addView(buildFileChip(context, block));
                case KV -> container.addView(buildKeyValue(context, block));
                case TABLE -> container.addView(buildTable(context, block));
                case HR -> container.addView(buildDivider(context));
                case PARA -> {
                    if (!block.text.trim().isEmpty()) {
                        container.addView(buildMarkdown(context, markwon, block.text));
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- parsing

    private enum Kind { PARA, CODE, CALLOUT, BUTTONS, FILE, KV, TABLE, HR }

    private static final class Block {
        final Kind kind;
        String text = "";       // PARA body / CODE body / CALLOUT body
        String meta = "";       // CODE lang / CALLOUT kind / FILE path / CALLOUT title
        final List<String> lines = new ArrayList<>(); // BUTTONS labels, KV rows, TABLE rows

        Block(Kind kind) {
            this.kind = kind;
        }
    }

    private static List<Block> parse(String content) {
        List<Block> blocks = new ArrayList<>();
        String[] raw = content.replace("\r\n", "\n").split("\n", -1);
        Block para = null;
        int i = 0;
        while (i < raw.length) {
            String line = raw[i];
            String trimmed = line.trim();

            // fenced code
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                para = flushPara(blocks, para);
                String fence = trimmed.substring(0, 3);
                String lang = trimmed.substring(3).trim();
                Block code = new Block(Kind.CODE);
                code.meta = lang;
                StringBuilder body = new StringBuilder();
                i++;
                while (i < raw.length && !raw[i].trim().startsWith(fence)) {
                    if (body.length() > 0) body.append('\n');
                    body.append(raw[i]);
                    i++;
                }
                i++; // closing fence
                code.text = body.toString();
                blocks.add(code);
                continue;
            }

            // :::component
            if (trimmed.startsWith(":::")) {
                String head = trimmed.substring(3).trim();
                String[] parts = head.split("\\s+", 2);
                String kindWord = parts[0].toLowerCase();
                String title = parts.length > 1 ? parts[1] : "";
                para = flushPara(blocks, para);
                StringBuilder body = new StringBuilder();
                i++;
                while (i < raw.length && !raw[i].trim().equals(":::")) {
                    if (body.length() > 0) body.append('\n');
                    body.append(raw[i]);
                    i++;
                }
                i++; // closing :::
                Block block = switch (kindWord) {
                    case "info", "note" -> new Block(Kind.CALLOUT);
                    case "warn", "warning" -> new Block(Kind.CALLOUT);
                    case "success", "tip" -> new Block(Kind.CALLOUT);
                    case "error", "danger", "important" -> new Block(Kind.CALLOUT);
                    case "buttons", "actions" -> new Block(Kind.BUTTONS);
                    case "file" -> new Block(Kind.FILE);
                    case "kv", "fields" -> new Block(Kind.KV);
                    default -> new Block(Kind.CALLOUT);
                };
                if (block.kind == Kind.CALLOUT) {
                    block.meta = kindWord;
                    block.text = body.toString();
                    if (!title.isEmpty()) {
                        block.text = title + "\n" + block.text;
                    }
                } else if (block.kind == Kind.FILE) {
                    // Path may sit in the header ( :::file path ) or on the first body line
                    String path = title;
                    if (path.isEmpty()) {
                        for (String l : body.toString().split("\n")) {
                            if (!l.trim().isEmpty()) {
                                path = l.trim();
                                break;
                            }
                        }
                    }
                    block.meta = path;
                } else {
                    for (String l : body.toString().split("\n")) {
                        l = l.trim();
                        if (l.startsWith("- ") || l.startsWith("* ")) {
                            l = l.substring(2).trim();
                        }
                        if (!l.isEmpty()) block.lines.add(l);
                    }
                }
                blocks.add(block);
                continue;
            }

            // GitHub alert: > [!NOTE] etc.
            if (trimmed.startsWith("> [!") || trimmed.startsWith(">[!")) {
                para = flushPara(blocks, para);
                Block callout = new Block(Kind.CALLOUT);
                String rest = trimmed.replaceFirst("^>\\s*\\[!", "").replaceFirst("\\]\\s*", "");
                String alertWord = rest.split("\\s+")[0].toLowerCase();
                callout.meta = switch (alertWord) {
                    case "note" -> "info";
                    case "tip" -> "success";
                    case "warning" -> "warn";
                    case "important", "caution" -> "error";
                    default -> "info";
                };
                StringBuilder body = new StringBuilder();
                i++;
                while (i < raw.length && raw[i].trim().startsWith(">")) {
                    String l = raw[i].trim().replaceFirst("^>\\s?", "");
                    if (body.length() > 0) body.append('\n');
                    body.append(l);
                    i++;
                }
                callout.text = body.toString();
                blocks.add(callout);
                continue;
            }

            // table: a | row followed by a |---| separator
            if (trimmed.startsWith("|") && trimmed.endsWith("|")
                    && i + 1 < raw.length && raw[i + 1].trim().matches("\\|[\\s:|-]+\\|")) {
                para = flushPara(blocks, para);
                Block table = new Block(Kind.TABLE);
                table.lines.add(trimmed);
                i += 2; // skip separator
                while (i < raw.length && raw[i].trim().startsWith("|") && raw[i].trim().endsWith("|")) {
                    table.lines.add(raw[i].trim());
                    i++;
                }
                blocks.add(table);
                continue;
            }

            // hr
            if (trimmed.matches("---+") || trimmed.matches("\\*\\*\\*+")) {
                para = flushPara(blocks, para);
                blocks.add(new Block(Kind.HR));
                i++;
                continue;
            }

            if (para == null) para = new Block(Kind.PARA);
            if (para.text.length() > 0) para.text += "\n";
            para.text += line;
            i++;
        }
        flushPara(blocks, para);
        return blocks;
    }

    private static Block flushPara(List<Block> blocks, Block para) {
        if (para != null && !para.text.trim().isEmpty()) {
            blocks.add(para);
        }
        return null;
    }

    // ---------------------------------------------------------------- views

    private static int dp(Context context, float value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics());
    }

    private static int attrColor(Context context, int attr) {
        return MaterialColors.getColor(context, attr, 0xFF888888);
    }

    private static TextView buildMarkdown(Context context, Markwon markwon, String text) {
        MaterialTextView tv = new MaterialTextView(context);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurface));
        tv.setTextIsSelectable(true);
        markwon.setMarkdown(tv, text);
        return tv;
    }

    private static View buildCodeBlock(Context context, Markwon markwon, Block block) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 10), dp(context, 6), dp(context, 6), dp(context, 6));
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFF1C1C21)));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.topMargin = dp(context, 4);
        cardParams.bottomMargin = dp(context, 4);
        card.setLayoutParams(cardParams);

        // header: language chip + copy button
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        MaterialTextView lang = new MaterialTextView(context);
        lang.setText(TextUtils.isEmpty(block.meta) ? "code" : block.meta.toLowerCase());
        lang.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        lang.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        lang.setTextColor(attrColor(context, com.google.android.material.R.attr.colorPrimary));
        header.addView(lang);

        View spacer = new View(context);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 0, 1f));

        MaterialButton copy = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        copy.setText("Copy");
        copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        copy.setAllCaps(false);
        copy.setMinHeight(0);
        copy.setMinWidth(0);
        copy.setPadding(dp(context, 10), 0, dp(context, 4), 0);
        copy.setOnClickListener(v -> copyToClipboard(context, block.text, "Code copied"));
        header.addView(copy);
        card.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        MaterialTextView code = new MaterialTextView(context);
        code.setText(block.text);
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        code.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurface));
        code.setTextIsSelectable(true);
        code.setHorizontallyScrolling(false);
        LinearLayout.LayoutParams codeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        codeParams.topMargin = dp(context, 2);
        card.addView(code, codeParams);
        return card;
    }

    private static View buildCallout(Context context, Markwon markwon, Block block) {
        String icon = switch (block.meta) {
            case "warn", "warning" -> "⚠️";
            case "success", "tip" -> "✅";
            case "error", "danger", "important" -> "⛔";
            default -> "ℹ️";
        };
        int accent = switch (block.meta) {
            case "warn", "warning" -> MaterialColors.getColor(context,
                    com.google.android.material.R.attr.colorTertiary, 0xFFF59E0B);
            case "success", "tip" -> MaterialColors.getColor(context,
                    com.google.android.material.R.attr.colorPrimary, 0xFF10B981);
            case "error", "danger", "important" -> MaterialColors.getColor(context,
                    com.google.android.material.R.attr.colorError, 0xFFEF4444);
            default -> MaterialColors.getColor(context,
                    com.google.android.material.R.attr.colorPrimary, 0xFF3B82F6);
        };

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8));

        View bar = new View(context);
        bar.setBackgroundColor(accent);
        row.addView(bar, new LinearLayout.LayoutParams(dp(context, 3), LinearLayout.LayoutParams.MATCH_PARENT));

        MaterialTextView iconView = new MaterialTextView(context);
        iconView.setText(icon);
        iconView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        iconParams.leftMargin = dp(context, 8);
        iconParams.topMargin = dp(context, 1);
        row.addView(iconView, iconParams);

        LinearLayout bodyCol = new LinearLayout(context);
        bodyCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        bodyParams.leftMargin = dp(context, 8);

        String body = block.text;
        String firstLine = body.contains("\n") ? body.substring(0, body.indexOf('\n')) : body;
        String rest = body.contains("\n") ? body.substring(body.indexOf('\n') + 1) : "";
        boolean hasTitle = !firstLine.trim().isEmpty() && firstLine.length() < 60 && !rest.isEmpty();
        if (hasTitle) {
            MaterialTextView title = new MaterialTextView(context);
            title.setText(firstLine.trim());
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            title.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurface));
            bodyCol.addView(title);
            body = rest;
        }
        if (!body.trim().isEmpty()) {
            MaterialTextView bodyView = new MaterialTextView(context);
            bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            bodyView.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant));
            bodyView.setTextIsSelectable(true);
            markwon.setMarkdown(bodyView, body.trim());
            bodyCol.addView(bodyView);
        }
        row.addView(bodyCol, bodyParams);

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = dp(context, 4);
        rowParams.bottomMargin = dp(context, 4);
        row.setLayoutParams(rowParams);
        return row;
    }

    private static View buildButtons(Context context, Block block, @Nullable Listener listener) {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(context, 4), 0, dp(context, 4));
        for (String entry : block.lines) {
            String label = entry;
            String payload = entry;
            int sep = entry.indexOf('|');
            if (sep > 0) {
                label = entry.substring(0, sep).trim();
                payload = entry.substring(sep + 1).trim();
            }
            MaterialButton button = new MaterialButton(context, null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle);
            button.setText(label);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            button.setAllCaps(false);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.rightMargin = dp(context, 6);
            final String fLabel = label, fPayload = payload;
            button.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onActionButton(fLabel, fPayload);
                }
            });
            row.addView(button, params);
        }
        scroll.addView(row);
        return scroll;
    }

    private static View buildFileChip(Context context, Block block) {
        LinearLayout chip = new LinearLayout(context);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(context, 10), dp(context, 6), dp(context, 4), dp(context, 6));
        chip.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF26262C)));

        MaterialTextView icon = new MaterialTextView(context);
        icon.setText("📄");
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        chip.addView(icon);

        MaterialTextView path = new MaterialTextView(context);
        path.setText(block.meta);
        path.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        path.setTypeface(Typeface.MONOSPACE);
        path.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurface));
        path.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        path.setSingleLine(true);
        LinearLayout.LayoutParams pathParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        pathParams.leftMargin = dp(context, 6);
        chip.addView(path, pathParams);

        MaterialButton copy = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        copy.setText("Copy path");
        copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        copy.setAllCaps(false);
        copy.setMinHeight(0);
        copy.setMinWidth(0);
        copy.setOnClickListener(v -> copyToClipboard(context, block.meta, "Path copied"));
        chip.addView(copy);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 4);
        params.bottomMargin = dp(context, 4);
        chip.setLayoutParams(params);
        return chip;
    }

    private static View buildKeyValue(Context context, Block block) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF26262C)));
        for (String row : block.lines) {
            int sep = row.indexOf(':');
            LinearLayout line = new LinearLayout(context);
            line.setOrientation(LinearLayout.HORIZONTAL);
            MaterialTextView key = new MaterialTextView(context);
            key.setText(sep > 0 ? row.substring(0, sep).trim() : row);
            key.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            key.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant));
            LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            line.addView(key, keyParams);
            MaterialTextView value = new MaterialTextView(context);
            value.setText(sep > 0 ? row.substring(sep + 1).trim() : "");
            value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            value.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurface));
            value.setGravity(Gravity.END);
            line.addView(value, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lineParams.topMargin = dp(context, 2);
            card.addView(line, lineParams);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 4);
        params.bottomMargin = dp(context, 4);
        card.setLayoutParams(params);
        return card;
    }

    private static View buildTable(Context context, Block block) {
        LinearLayout table = new LinearLayout(context);
        table.setOrientation(LinearLayout.VERTICAL);
        int colorOn = attrColor(context, com.google.android.material.R.attr.colorOnSurface);
        int colorDim = attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant);
        for (int r = 0; r < block.lines.size(); r++) {
            String[] cells = block.lines.get(r).split("\\|", -1);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(context, 6), dp(context, 4), dp(context, 6), dp(context, 4));
            if (r == 0) {
                row.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                        MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF26262C)));
            }
            for (int c = 1; c < cells.length - 1; c++) {
                MaterialTextView cell = new MaterialTextView(context);
                cell.setText(cells[c].trim());
                cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                cell.setTextColor(r == 0 ? colorOn : colorDim);
                if (r == 0) cell.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                cell.setMaxLines(3);
                cell.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(cell, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            }
            table.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            if (r == 0) {
                View sep = new View(context);
                sep.setBackgroundColor(MaterialColors.getColor(context,
                        com.google.android.material.R.attr.colorOutlineVariant, 0xFF3A3A42));
                table.addView(sep, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 1)));
            }
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 4);
        params.bottomMargin = dp(context, 4);
        table.setLayoutParams(params);
        return table;
    }

    private static View buildDivider(Context context) {
        View sep = new View(context);
        sep.setBackgroundColor(MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorOutlineVariant, 0xFF3A3A42));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 1));
        params.topMargin = dp(context, 6);
        params.bottomMargin = dp(context, 6);
        sep.setLayoutParams(params);
        return sep;
    }

    /** Copies {@code text} to the clipboard and shows a short toast. */
    public static void copyToClipboard(Context context, String text, String toast) {
        ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("stanley", text));
            Toast.makeText(context, toast, Toast.LENGTH_SHORT).show();
        }
    }
}
