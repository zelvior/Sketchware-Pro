package pro.sketchware.ai;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.Chip;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.noties.markwon.Markwon;

/**
 * Renders assistant message content as rich, interactive components instead of
 * plain markdown. Component set (documented to the model in {@code AiSettings}):
 *
 * <pre>
 * ```lang ... ```               code card + copy (```diff gets +/- coloring)
 * :::info|warn|success|error    callout (GitHub &gt; [!NOTE] alerts too)
 * :::buttons / - Label          quick-reply action buttons
 * :::file path                  file chip + copy path
 * :::kv / Key: Value            key-value card
 * GFM | a | b | tables          native table
 * ---                           divider
 * :::image url | caption        image card (Glide)
 * :::progress 42 | label        progress bar (or "indeterminate")
 * :::loading label              spinner row
 * :::steps / done|fail|pending  status step list
 * :::details Title / body       collapsible section
 * :::quote Author / body        quote card
 * :::bars / Label: 42           horizontal bar chart
 * :::timeline / 12:04 | text    timeline list
 * :::link url | title | desc    rich link card
 * :::cmd command                terminal card + copy + run
 * :::color #hex | name          color swatch + copy
 * :::tags a, b, c               chip row
 * :::result pass|fail|warn      hero result card
 * :::secret value               masked reveal + copy
 * :::stats / Label: value       stat cards row
 * :::map label | lat,lng        map card + open in maps
 * - [x] / - [ ] task lines      checklist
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
                case CODE -> container.addView(buildCodeBlock(context, block));
                case CALLOUT -> container.addView(buildCallout(context, markwon, block));
                case BUTTONS -> container.addView(buildButtons(context, block, listener));
                case FILE -> container.addView(buildFileChip(context, block));
                case KV -> container.addView(buildKeyValue(context, block));
                case TABLE -> container.addView(buildTable(context, block));
                case HR -> container.addView(buildDivider(context));
                case IMAGE -> container.addView(buildImage(context, block));
                case PROGRESS -> container.addView(buildProgress(context, block));
                case LOADING -> container.addView(buildLoading(context, block));
                case STEPS -> container.addView(buildSteps(context, block));
                case DETAILS -> container.addView(buildDetails(context, markwon, block));
                case QUOTE -> container.addView(buildQuote(context, markwon, block));
                case BARS -> container.addView(buildBars(context, block));
                case TIMELINE -> container.addView(buildTimeline(context, block));
                case LINK -> container.addView(buildLink(context, block));
                case CMD -> container.addView(buildCmd(context, block, listener));
                case COLOR -> container.addView(buildColor(context, block));
                case TAGS -> container.addView(buildTags(context, block));
                case RESULT -> container.addView(buildResult(context, block));
                case SECRET -> container.addView(buildSecret(context, block));
                case STATS -> container.addView(buildStats(context, block));
                case MAP -> container.addView(buildMap(context, block));
                case TASKS -> container.addView(buildTasks(context, block));
                case PARA -> {
                    if (!block.text.trim().isEmpty()) {
                        container.addView(buildMarkdown(context, markwon, linkify(block.text)));
                    }
                }
            }
        }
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

    // ---------------------------------------------------------------- parsing

    private enum Kind {
        PARA, CODE, CALLOUT, BUTTONS, FILE, KV, TABLE, HR,
        IMAGE, PROGRESS, LOADING, STEPS, DETAILS, QUOTE, BARS, TIMELINE,
        LINK, CMD, COLOR, TAGS, RESULT, SECRET, STATS, MAP, TASKS
    }

    private static final class Block {
        final Kind kind;
        String text = "";       // body text (CODE/CALLOUT/PARA/DETAILS/QUOTE...)
        String meta = "";       // CODE lang / CALLOUT kind / FILE path / headers
        final List<String> lines = new ArrayList<>(); // list-ish bodies

        Block(Kind kind) {
            this.kind = kind;
        }
    }

    private static String[] split2(String s) {
        int idx = -1;
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                idx = i;
                break;
            }
        }
        if (idx < 0) return new String[]{s};
        return new String[]{s.substring(0, idx), s.substring(idx).trim()};
    }

    private static List<Block> parse(String content) {
        List<Block> blocks = new ArrayList<>();
        String[] raw = content.replace("\r\n", "\n").split("\n", -1);
        Block para = null;
        int i = 0;
        while (i < raw.length) {
            String line = raw[i];
            String trimmed = line.trim();

            // fenced code (``` or ~~~)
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
                i++;
                code.text = body.toString();
                blocks.add(code);
                continue;
            }

            // :::component
            if (trimmed.startsWith(":::")) {
                String head = trimmed.substring(3).trim();
                if (head.isEmpty()) {
                    i++; // stray closer — ignore
                    continue;
                }
                String[] parts = split2(head);
                String kindWord = parts[0].toLowerCase(Locale.ROOT);
                String title = parts.length > 1 ? parts[1] : "";
                para = flushPara(blocks, para);
                i++;
                if (isSingleLineKind(kindWord) && !title.isEmpty()) {
                    // Self-closing form: :::image url | caption (no closing ::: needed)
                    if (i < raw.length && raw[i].trim().equals(":::")) i++;
                    blocks.add(makeComponent(kindWord, title, ""));
                    continue;
                }
                StringBuilder body = new StringBuilder();
                while (i < raw.length && !raw[i].trim().startsWith(":::")) {
                    if (body.length() > 0) body.append('\n');
                    body.append(raw[i]);
                    i++;
                }
                // Consume an exact ":::" closer; leave ":::kind ..." lines for the main loop
                if (i < raw.length && raw[i].trim().equals(":::")) i++;
                blocks.add(makeComponent(kindWord, title, body.toString()));
                continue;
            }

            // GitHub alert: > [!NOTE] etc.
            if (trimmed.startsWith("> [!") || trimmed.startsWith(">[!")) {
                para = flushPara(blocks, para);
                Block callout = new Block(Kind.CALLOUT);
                String rest = trimmed.replaceFirst("^>\\s*\\[!", "").replaceFirst("\\]\\s*", "");
                String alertWord = rest.split("\\s+")[0].toLowerCase(Locale.ROOT);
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

            // task list: consecutive "- [x] " / "- [ ] " lines
            if (trimmed.matches("[-*] \\[[ xX]!?].*")) {
                para = flushPara(blocks, para);
                Block tasks = new Block(Kind.TASKS);
                while (i < raw.length && raw[i].trim().matches("[-*] \\[[ xX]!?].*")) {
                    tasks.lines.add(raw[i].trim());
                    i++;
                }
                blocks.add(tasks);
                continue;
            }

            // GFM table
            if (trimmed.startsWith("|") && trimmed.endsWith("|")
                    && i + 1 < raw.length && raw[i + 1].trim().matches("\\|[\\s:|-]+\\|")) {
                para = flushPara(blocks, para);
                Block table = new Block(Kind.TABLE);
                table.lines.add(trimmed);
                i += 2;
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

    private static boolean isSingleLineKind(String kindWord) {
        return switch (kindWord) {
            case "image", "img", "progress", "loading", "spinner", "cmd", "terminal", "sh", "shell",
                 "color", "swatch", "map", "location", "secret", "token", "result", "verdict",
                 "tags", "chips", "link", "file" -> true;
            default -> false;
        };
    }

    private static Block makeComponent(String kindWord, String title, String body) {
        Block block = switch (kindWord) {
            case "info", "note", "warn", "warning", "success", "tip", "error", "danger", "important" -> new Block(Kind.CALLOUT);
            case "buttons", "actions" -> new Block(Kind.BUTTONS);
            case "file" -> new Block(Kind.FILE);
            case "kv", "fields" -> new Block(Kind.KV);
            case "image", "img" -> new Block(Kind.IMAGE);
            case "progress" -> new Block(Kind.PROGRESS);
            case "loading", "spinner" -> new Block(Kind.LOADING);
            case "steps", "checklist_status" -> new Block(Kind.STEPS);
            case "details", "collapsible", "spoiler" -> new Block(Kind.DETAILS);
            case "quote", "citation" -> new Block(Kind.QUOTE);
            case "bars", "chart" -> new Block(Kind.BARS);
            case "timeline", "history" -> new Block(Kind.TIMELINE);
            case "link" -> new Block(Kind.LINK);
            case "cmd", "terminal", "sh", "shell" -> new Block(Kind.CMD);
            case "color", "swatch" -> new Block(Kind.COLOR);
            case "tags", "chips" -> new Block(Kind.TAGS);
            case "result", "verdict" -> new Block(Kind.RESULT);
            case "secret", "token" -> new Block(Kind.SECRET);
            case "stats", "metrics" -> new Block(Kind.STATS);
            case "map", "location" -> new Block(Kind.MAP);
            default -> new Block(Kind.CALLOUT);
        };

        if (block.kind == Kind.CALLOUT) {
            block.meta = kindWord;
            block.text = title.isEmpty() ? body : title + "\n" + body;
        } else if (block.kind == Kind.FILE) {
            String path = title;
            if (path.isEmpty()) {
                for (String l : body.split("\n")) {
                    if (!l.trim().isEmpty()) {
                        path = l.trim();
                        break;
                    }
                }
            }
            block.meta = path;
        } else if (block.kind == Kind.DETAILS || block.kind == Kind.QUOTE) {
            block.meta = title; // title / author
            block.text = body;
        } else if (block.kind == Kind.CMD || block.kind == Kind.SECRET
                || block.kind == Kind.IMAGE || block.kind == Kind.LINK
                || block.kind == Kind.COLOR || block.kind == Kind.MAP
                || block.kind == Kind.PROGRESS || block.kind == Kind.LOADING
                || block.kind == Kind.RESULT || block.kind == Kind.TAGS) {
            block.meta = title; // header-only components (may be empty)
            block.text = body;
            for (String l : body.split("\n")) {
                if (!l.trim().isEmpty()) block.lines.add(l.trim());
            }
        } else {
            // list-style components (buttons, kv, steps, bars, timeline, stats)
            block.meta = title;
            for (String l : body.split("\n")) {
                l = l.trim();
                if (l.startsWith("- ") || l.startsWith("* ")) {
                    l = l.substring(2).trim();
                }
                if (!l.isEmpty()) block.lines.add(l);
            }
        }
        return block;
    }

    private static String linkify(String text) {
        // Turn bare URLs into markdown links so Markwon renders them clickable
        return text.replaceAll("(?<![\\[(\"'=])(https?://[^\\s)>\"']+)", "[$1]($1)");
    }

    // ---------------------------------------------------------------- helpers

    private static int dp(Context context, float value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics());
    }

    private static int attrColor(Context context, int attr) {
        return MaterialColors.getColor(context, attr, 0xFF888888);
    }

    private static LinearLayout.LayoutParams margins(int w, int h, int top, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = top;
        p.bottomMargin = bottom;
        return p;
    }

    private static MaterialTextView label(Context context, String text, float sp, int color, boolean bold) {
        MaterialTextView tv = new MaterialTextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return tv;
    }

    private static void openUrl(Context context, String url) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- markdown

    private static TextView buildMarkdown(Context context, Markwon markwon, String text) {
        MaterialTextView tv = new MaterialTextView(context);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurface));
        tv.setTextIsSelectable(true);
        markwon.setMarkdown(tv, text);
        return tv;
    }

    // ---------------------------------------------------------------- components

    private static View buildCodeBlock(Context context, Block block) {
        boolean isDiff = "diff".equalsIgnoreCase(block.meta);
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 10), dp(context, 6), dp(context, 6), dp(context, 6));
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFF1C1C21)));
        card.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        MaterialTextView lang = label(context,
                TextUtils.isEmpty(block.meta) ? "code" : block.meta.toLowerCase(Locale.ROOT),
                11, attrColor(context, com.google.android.material.R.attr.colorPrimary), true);
        header.addView(lang);
        header.addView(new View(context), new LinearLayout.LayoutParams(0, 0, 1f));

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
        card.addView(header, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, 0));

        if (isDiff) {
            LinearLayout diffCol = new LinearLayout(context);
            diffCol.setOrientation(LinearLayout.VERTICAL);
            for (String l : block.text.split("\n", -1)) {
                MaterialTextView lineView = new MaterialTextView(context);
                lineView.setText(l);
                lineView.setTypeface(Typeface.MONOSPACE);
                lineView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                lineView.setTextIsSelectable(true);
                String t = l.trim();
                if (t.startsWith("+") && !t.startsWith("+++")) {
                    lineView.setTextColor(0xFF7ED6A2);
                    lineView.setBackgroundColor(0x2222C55E);
                } else if (t.startsWith("-") && !t.startsWith("---")) {
                    lineView.setTextColor(0xFFFF8A80);
                    lineView.setBackgroundColor(0x22EF4444);
                } else {
                    lineView.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurface));
                }
                diffCol.addView(lineView);
            }
            card.addView(diffCol, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 2), 0));
        } else {
            MaterialTextView code = new MaterialTextView(context);
            code.setText(block.text);
            code.setTypeface(Typeface.MONOSPACE);
            code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            code.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurface));
            code.setTextIsSelectable(true);
            code.setHorizontallyScrolling(false);
            card.addView(code, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 2), 0));
        }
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

        MaterialTextView iconView = label(context, icon, 15, 0, false);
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
            bodyCol.addView(label(context, firstLine.trim(), 13,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurface), true));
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
        row.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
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
                if (listener != null) listener.onActionButton(fLabel, fPayload);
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

        chip.addView(label(context, "📄", 13, 0, false));
        MaterialTextView path = label(context, block.meta, 12,
                attrColor(context, com.google.android.material.R.attr.colorOnSurface), false);
        path.setTypeface(Typeface.MONOSPACE);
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

        chip.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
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
            line.addView(label(context, sep > 0 ? row.substring(0, sep).trim() : row, 12,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false),
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            MaterialTextView value = label(context, sep > 0 ? row.substring(sep + 1).trim() : "", 12,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurface), false);
            value.setGravity(Gravity.END);
            line.addView(value);
            card.addView(line, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 2), 0));
        }
        card.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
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
                MaterialTextView cell = label(context, cells[c].trim(), 12, r == 0 ? colorOn : colorDim, r == 0);
                cell.setMaxLines(3);
                cell.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            }
            table.addView(row);
            if (r == 0) {
                View sep = new View(context);
                sep.setBackgroundColor(MaterialColors.getColor(context,
                        com.google.android.material.R.attr.colorOutlineVariant, 0xFF3A3A42));
                table.addView(sep, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 1)));
            }
        }
        table.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
        return table;
    }

    private static View buildDivider(Context context) {
        View sep = new View(context);
        sep.setBackgroundColor(MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorOutlineVariant, 0xFF3A3A42));
        sep.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                dp(context, 1), dp(context, 6), dp(context, 6)));
        return sep;
    }

    private static View buildImage(Context context, Block block) {
        String header = block.meta;
        String url = header;
        String caption = "";
        int sep = header.indexOf('|');
        if (sep > 0) {
            url = header.substring(0, sep).trim();
            caption = header.substring(sep + 1).trim();
        }
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 6));
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF26262C)));

        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setAdjustViewBounds(true);
        image.setMaxHeight(dp(context, 260));
        try {
            Glide.with(context).load(url).centerInside().into(image);
        } catch (Exception ignored) {
        }
        card.addView(image, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, 0));

        LinearLayout foot = new LinearLayout(context);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.addView(label(context, caption.isEmpty() ? "image" : caption, 11,
                attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        MaterialButton open = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        open.setText("Open");
        open.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        open.setAllCaps(false);
        open.setMinHeight(0);
        open.setMinWidth(0);
        open.setOnClickListener(v -> openUrl(context, url));
        foot.addView(open);
        MaterialButton copy = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        copy.setText("Copy link");
        copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        copy.setAllCaps(false);
        copy.setMinHeight(0);
        copy.setMinWidth(0);
        copy.setOnClickListener(v -> copyToClipboard(context, url, "Link copied"));
        foot.addView(copy);
        card.addView(foot);

        card.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
        return card;
    }

    private static View buildProgress(Context context, Block block) {
        String header = block.meta;
        String pctPart = header;
        String title = "";
        int sep = header.indexOf('|');
        if (sep > 0) {
            pctPart = header.substring(0, sep).trim();
            title = header.substring(sep + 1).trim();
        }
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.addView(label(context, title.isEmpty() ? "Progress" : title, 12,
                attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearProgressIndicator bar = new LinearProgressIndicator(context);
        boolean indeterminate = pctPart.toLowerCase(Locale.ROOT).contains("indet");
        if (!indeterminate) {
            int pct = 0;
            try {
                pct = (int) Double.parseDouble(pctPart.replace("%", "").trim());
            } catch (NumberFormatException ignored) {
            }
            pct = Math.max(0, Math.min(100, pct));
            bar.setMax(100);
            bar.setProgress(pct);
            head.addView(label(context, pct + "%", 12,
                    attrColor(context, com.google.android.material.R.attr.colorPrimary), true));
        } else {
            bar.setIndeterminate(true);
        }
        wrap.addView(head, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 2)));
        wrap.addView(bar, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, dp(context, 4)));
        return wrap;
    }

    private static View buildLoading(Context context, Block block) {
        String title = block.meta.isEmpty() ? "Working…" : block.meta;
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(context, 4), 0, dp(context, 4));
        LinearProgressIndicator spinner = new LinearProgressIndicator(context);
        spinner.setIndeterminate(true);
        row.addView(spinner, new LinearLayout.LayoutParams(dp(context, 56), LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(context, 10);
        row.addView(label(context, title, 12,
                attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false), lp);
        return row;
    }

    private static View buildSteps(Context context, Block block) {
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(context, 4), dp(context, 2), dp(context, 4), dp(context, 2));
        int n = 0;
        for (String step : block.lines) {
            n++;
            String status = "pending";
            String text = step;
            String t = step.trim();
            if (t.matches("(?i)^(done|ok|pass|passed|x)\\b.*")) {
                status = "done";
                text = t.replaceFirst("(?i)^(done|ok|pass|passed|x)\\b\\s*[:\\-]?\\s*", "");
            } else if (t.matches("(?i)^(fail|failed|error|!)\\b.*")) {
                status = "fail";
                text = t.replaceFirst("(?i)^(fail|failed|error|!)\\b\\s*[:\\-]?\\s*", "");
            } else if (t.matches("(?i)^(pending|todo|wait|…)\\b.*")) {
                text = t.replaceFirst("(?i)^(pending|todo|wait|…)\\b\\s*[:\\-]?\\s*", "");
            } else if (t.matches("\\[[ xX!]\\].*")) {
                char c = t.charAt(1);
                status = c == 'x' || c == 'X' ? "done" : c == '!' ? "fail" : "pending";
                text = t.substring(3).trim();
            }
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);
            String icon = switch (status) {
                case "done" -> "✅";
                case "fail" -> "❌";
                default -> "⏳";
            };
            row.addView(label(context, icon, 12, 0, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(context, 8);
            MaterialTextView tv = label(context, text, 13,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurface), false);
            tv.setTextIsSelectable(true);
            row.addView(tv, lp);
            col.addView(row, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 3), 0));
        }
        return col;
    }

    private static View buildDetails(Context context, Markwon markwon, Block block) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6));
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF26262C)));

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        MaterialTextView arrow = label(context, "▶", 11,
                attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false);
        head.addView(arrow);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(context, 8);
        head.addView(label(context, block.meta.isEmpty() ? "Details" : block.meta, 13,
                attrColor(context, com.google.android.material.R.attr.colorOnSurface), true), titleLp);
        card.addView(head, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 2)));

        MaterialTextView body = new MaterialTextView(context);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        body.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant));
        body.setTextIsSelectable(true);
        markwon.setMarkdown(body, block.text.trim());
        body.setVisibility(View.GONE);
        card.addView(body, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 2), dp(context, 4)));

        head.setOnClickListener(v -> {
            boolean open = body.getVisibility() == View.VISIBLE;
            body.setVisibility(open ? View.GONE : View.VISIBLE);
            arrow.setText(open ? "▶" : "▼");
        });
        card.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
        return card;
    }

    private static View buildQuote(Context context, Markwon markwon, Block block) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setPadding(0, dp(context, 4), 0, dp(context, 4));

        View bar = new View(context);
        bar.setBackgroundColor(MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorOutlineVariant, 0xFF3A3A42));
        row.addView(bar, new LinearLayout.LayoutParams(dp(context, 3), LinearLayout.LayoutParams.MATCH_PARENT));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        colLp.leftMargin = dp(context, 10);

        MaterialTextView body = new MaterialTextView(context);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        body.setTypeface(Typeface.create("sans-serif", Typeface.ITALIC));
        body.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant));
        body.setTextIsSelectable(true);
        markwon.setMarkdown(body, block.text.trim());
        col.addView(body);
        if (!block.meta.isEmpty()) {
            col.addView(label(context, "— " + block.meta, 11,
                    attrColor(context, com.google.android.material.R.attr.colorOutline), false),
                    margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), 0));
        }
        row.addView(col, colLp);
        return row;
    }

    private static View buildBars(Context context, Block block) {
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(context, 4), dp(context, 2), dp(context, 4), dp(context, 2));
        double max = 0;
        List<String[]> rows = new ArrayList<>();
        for (String row : block.lines) {
            int sep = row.indexOf(':');
            String lbl = sep > 0 ? row.substring(0, sep).trim() : row;
            double val = 0;
            try {
                val = Double.parseDouble(sep > 0 ? row.substring(sep + 1).trim().replace("%", "") : "0");
            } catch (NumberFormatException ignored) {
            }
            max = Math.max(max, val);
            rows.add(new String[]{lbl, String.valueOf(val)});
        }
        if (max <= 0) max = 1;
        for (String[] row : rows) {
            LinearLayout line = new LinearLayout(context);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(label(context, row[0], 11,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false),
                    new LinearLayout.LayoutParams(dp(context, 72), LinearLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout barWrap = new LinearLayout(context);
            barWrap.setOrientation(LinearLayout.HORIZONTAL);
            View bar = new View(context);
            int barW = (int) (dp(context, 160) * (Double.parseDouble(row[1]) / max));
            GradientDrawable barBg = new GradientDrawable();
            barBg.setCornerRadius(dp(context, 3));
            barBg.setColor(MaterialColors.getColor(context,
                    com.google.android.material.R.attr.colorPrimary, 0xFF4F46E5));
            bar.setBackground(barBg);
            barWrap.addView(bar, new LinearLayout.LayoutParams(Math.max(barW, dp(context, 2)), dp(context, 10)));
            LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            line.addView(barWrap, wrapLp);
            line.addView(label(context, row[1], 11,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurface), true));
            col.addView(line, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 3), 0));
        }
        return col;
    }

    private static View buildTimeline(Context context, Block block) {
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(context, 4), dp(context, 2), dp(context, 4), dp(context, 2));
        for (String entry : block.lines) {
            String time = "";
            String text = entry;
            int sep = entry.indexOf('|');
            if (sep > 0) {
                time = entry.substring(0, sep).trim();
                text = entry.substring(sep + 1).trim();
            } else {
                int colon = entry.indexOf(':');
                if (colon > 0 && colon < 6) {
                    time = entry.substring(0, colon).trim();
                    text = entry.substring(colon + 1).trim();
                }
            }
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);
            row.addView(label(context, "●", 10,
                    attrColor(context, com.google.android.material.R.attr.colorPrimary), false));
            LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            timeLp.leftMargin = dp(context, 6);
            timeLp.rightMargin = dp(context, 8);
            row.addView(label(context, time, 11,
                    attrColor(context, com.google.android.material.R.attr.colorOutline), true), timeLp);
            MaterialTextView tv = label(context, text, 12,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurface), false);
            tv.setTextIsSelectable(true);
            row.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            col.addView(row, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 3), 0));
        }
        return col;
    }

    private static View buildLink(Context context, Block block) {
        String header = block.meta;
        String url = header, title = "", desc = "";
        String[] parts = header.split("\\|", -1);
        if (parts.length >= 1) url = parts[0].trim();
        if (parts.length >= 2) title = parts[1].trim();
        if (parts.length >= 3) desc = parts[2].trim();
        if (title.isEmpty()) title = url;

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF26262C)));

        card.addView(label(context, title, 13,
                attrColor(context, com.google.android.material.R.attr.colorPrimary), true));
        String host;
        try {
            host = Uri.parse(url).getHost();
        } catch (Exception e) {
            host = url;
        }
        card.addView(label(context, host == null ? url : host, 11,
                attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false),
                margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 2), 0));
        if (!desc.isEmpty()) {
            card.addView(label(context, desc, 12,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurface), false),
                    margins(LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), 0));
        }
        MaterialButton open = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        open.setText("Open link");
        open.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        open.setAllCaps(false);
        open.setMinHeight(0);
        open.setMinWidth(0);
        open.setOnClickListener(v -> openUrl(context, url));
        card.addView(open);
        card.setOnClickListener(v -> openUrl(context, url));
        card.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
        return card;
    }

    private static View buildCmd(Context context, Block block, @Nullable Listener listener) {
        String cmd = block.meta;
        String payload = "";
        int sep = cmd.indexOf('|');
        if (sep > 0) {
            payload = block.meta.substring(sep + 1).trim();
            cmd = block.meta.substring(0, sep).trim();
        }
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 12), dp(context, 6), dp(context, 8), dp(context, 6));
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFF141418)));

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label(context, "$", 13,
                attrColor(context, com.google.android.material.R.attr.colorPrimary), true));
        LinearLayout.LayoutParams cmdLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cmdLp.leftMargin = dp(context, 8);
        MaterialTextView cmdView = label(context, cmd, 12,
                attrColor(context, com.google.android.material.R.attr.colorOnSurface), false);
        cmdView.setTypeface(Typeface.MONOSPACE);
        cmdView.setTextIsSelectable(true);
        head.addView(cmdView, cmdLp);

        final String fPayload = sep > 0 ? payload : "run: " + cmd;
        MaterialButton run = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        run.setText("Run");
        run.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        run.setAllCaps(false);
        run.setMinHeight(0);
        run.setMinWidth(0);
        run.setOnClickListener(v -> {
            if (listener != null) listener.onActionButton("Run", fPayload);
        });
        head.addView(run);
        MaterialButton copy = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        copy.setText("Copy");
        copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        copy.setAllCaps(false);
        copy.setMinHeight(0);
        copy.setMinWidth(0);
        copy.setOnClickListener(v -> copyToClipboard(context, cmd, "Command copied"));
        head.addView(copy);

        card.addView(head, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 2), dp(context, 2)));
        card.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
        return card;
    }

    private static View buildColor(Context context, Block block) {
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        List<String> entries = new ArrayList<>();
        if (!block.meta.isEmpty()) entries.add(block.meta);
        entries.addAll(block.lines);
        for (String entry : entries) {
            String hex = entry;
            String name = "";
            int sep = entry.indexOf('|');
            if (sep > 0) {
                hex = entry.substring(0, sep).trim();
                name = entry.substring(sep + 1).trim();
            }
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            View swatch = new View(context);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(context, 6));
            try {
                bg.setColor(android.graphics.Color.parseColor(hex));
            } catch (IllegalArgumentException e) {
                bg.setColor(0xFF888888);
            }
            swatch.setBackground(bg);
            row.addView(swatch, new LinearLayout.LayoutParams(dp(context, 32), dp(context, 32)));
            LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            textLp.leftMargin = dp(context, 10);
            LinearLayout textCol = new LinearLayout(context);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.addView(label(context, name.isEmpty() ? hex : name, 12,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurface), true));
            textCol.addView(label(context, hex, 11,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false));
            row.addView(textCol, textLp);
            MaterialButton copy = new MaterialButton(context, null,
                    com.google.android.material.R.attr.borderlessButtonStyle);
            copy.setText("Copy");
            copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            copy.setAllCaps(false);
            copy.setMinHeight(0);
            copy.setMinWidth(0);
            final String fHex = hex;
            copy.setOnClickListener(v -> copyToClipboard(context, fHex, "Color copied"));
            row.addView(copy);
            col.addView(row, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 3), 0));
        }
        return col;
    }

    private static View buildTags(Context context, Block block) {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(context, 2), 0, dp(context, 2));
        List<String> tags = new ArrayList<>();
        if (!block.meta.isEmpty()) {
            for (String t : block.meta.split(",")) if (!t.trim().isEmpty()) tags.add(t.trim());
        }
        for (String line : block.lines) {
            for (String t : line.split(",")) if (!t.trim().isEmpty()) tags.add(t.trim());
        }
        for (String tag : tags) {
            Chip chip = new Chip(context);
            chip.setText(tag);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            chip.setCheckable(false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            p.rightMargin = dp(context, 6);
            row.addView(chip, p);
        }
        scroll.addView(row);
        return scroll;
    }

    private static View buildResult(Context context, Block block) {
        String header = block.meta;
        String status = "pass";
        String title = header;
        String subtitle = "";
        String[] parts = header.split("\\|", -1);
        String first = parts[0].trim();
        String lower = first.toLowerCase(Locale.ROOT);
        if (lower.equals("pass") || lower.equals("ok") || lower.equals("success")
                || lower.equals("fail") || lower.equals("failed") || lower.equals("error")
                || lower.equals("warn") || lower.equals("warning")) {
            status = lower.equals("ok") ? "pass" : lower.equals("failed") ? "fail"
                    : lower.equals("warning") ? "warn" : lower;
            title = parts.length > 1 ? parts[1].trim() : "";
            subtitle = parts.length > 2 ? parts[2].trim() : "";
        } else if (parts.length >= 2) {
            title = parts[0].trim();
            subtitle = parts[1].trim();
        }
        String icon = switch (status) {
            case "fail" -> "❌";
            case "warn" -> "⚠️";
            default -> "✅";
        };
        int accent = switch (status) {
            case "fail" -> MaterialColors.getColor(context,
                    com.google.android.material.R.attr.colorError, 0xFFEF4444);
            case "warn" -> MaterialColors.getColor(context,
                    com.google.android.material.R.attr.colorTertiary, 0xFFF59E0B);
            default -> MaterialColors.getColor(context,
                    com.google.android.material.R.attr.colorPrimary, 0xFF10B981);
        };

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(context, 14));
        bg.setColor((accent & 0x00FFFFFF) | 0x22000000);
        card.setBackground(bg);

        card.addView(label(context, icon, 28, 0, false));
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        colLp.leftMargin = dp(context, 12);
        col.addView(label(context, title.isEmpty() ? "Result" : title, 15,
                attrColor(context, com.google.android.material.R.attr.colorOnSurface), true));
        if (!subtitle.isEmpty()) {
            col.addView(label(context, subtitle, 12,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false),
                    margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 2), 0));
        }
        card.addView(col, colLp);
        card.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
        return card;
    }

    private static View buildSecret(Context context, Block block) {
        String value = block.meta;
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(context, 12), dp(context, 8), dp(context, 6), dp(context, 8));
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF26262C)));

        MaterialTextView masked = label(context, "••••••••••••", 14,
                attrColor(context, com.google.android.material.R.attr.colorOnSurface), false);
        masked.setTypeface(Typeface.MONOSPACE);
        LinearLayout.LayoutParams maskLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        card.addView(masked, maskLp);

        MaterialButton reveal = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        reveal.setText("Reveal");
        reveal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        reveal.setAllCaps(false);
        reveal.setMinHeight(0);
        reveal.setMinWidth(0);
        final boolean[] shown = {false};
        reveal.setOnClickListener(v -> {
            shown[0] = !shown[0];
            masked.setText(shown[0] ? value : "••••••••••••");
            reveal.setText(shown[0] ? "Hide" : "Reveal");
        });
        card.addView(reveal);
        MaterialButton copy = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        copy.setText("Copy");
        copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        copy.setAllCaps(false);
        copy.setMinHeight(0);
        copy.setMinWidth(0);
        copy.setOnClickListener(v -> copyToClipboard(context, value, "Secret copied"));
        card.addView(copy);

        card.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
        return card;
    }

    private static View buildStats(Context context, Block block) {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(context, 2), 0, dp(context, 2));
        List<String> entries = new ArrayList<>();
        if (!block.meta.isEmpty()) entries.add(block.meta);
        entries.addAll(block.lines);
        for (String entry : entries) {
            int sep = entry.indexOf(':');
            String lbl = sep > 0 ? entry.substring(0, sep).trim() : entry;
            String val = sep > 0 ? entry.substring(sep + 1).trim() : "";
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10));
            card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF26262C)));
            card.addView(label(context, val, 19,
                    attrColor(context, com.google.android.material.R.attr.colorPrimary), true));
            card.addView(label(context, lbl, 11,
                    attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false),
                    margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 2), 0));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.rightMargin = dp(context, 8);
            row.addView(card, cardLp);
        }
        scroll.addView(row);
        return scroll;
    }

    private static View buildMap(Context context, Block block) {
        String header = block.meta;
        String label = header;
        String coords = "";
        int sep = header.indexOf('|');
        if (sep > 0) {
            label = header.substring(0, sep).trim();
            coords = header.substring(sep + 1).trim();
        }
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(context, 12), dp(context, 8), dp(context, 6), dp(context, 8));
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF26262C)));

        card.addView(label(context, "📍", 16, 0, false));
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        colLp.leftMargin = dp(context, 8);
        col.addView(label(context, label, 12,
                attrColor(context, com.google.android.material.R.attr.colorOnSurface), true));
        col.addView(label(context, coords, 11,
                attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant), false));
        card.addView(col, colLp);

        MaterialButton open = new MaterialButton(context, null,
                com.google.android.material.R.attr.borderlessButtonStyle);
        open.setText("Open in maps");
        open.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        open.setAllCaps(false);
        open.setMinHeight(0);
        open.setMinWidth(0);
        open.setOnClickListener(v -> {
            String uri = coords.isEmpty()
                    ? "geo:0,0?q=" + Uri.encode(label)
                    : "geo:" + coords.replace(" ", "") + "?q=" + Uri.encode(coords + "(" + label + ")");
            openUrl(context, uri);
        });
        card.addView(open);

        card.setLayoutParams(margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 4), dp(context, 4)));
        return card;
    }

    private static View buildTasks(Context context, Block block) {
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(context, 2), dp(context, 2), dp(context, 2), dp(context, 2));
        for (String entry : block.lines) {
            String t = entry.trim();
            char state = ' ';
            if (t.length() > 3 && t.charAt(2) == '[') {
                state = t.charAt(3);
            }
            String text = t.length() > 5 ? t.substring(5).trim() : t;
            MaterialCheckBox box = new MaterialCheckBox(context);
            box.setChecked(state == 'x' || state == 'X');
            box.setText(text);
            box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            box.setTextColor(attrColor(context, com.google.android.material.R.attr.colorOnSurface));
            box.setTextIsSelectable(false);
            col.addView(box, margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 1), 0));
        }
        return col;
    }
}
