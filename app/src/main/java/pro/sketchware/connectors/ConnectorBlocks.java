package pro.sketchware.connectors;

import androidx.annotation.NonNull;

import com.besome.sketch.editor.LogicEditorActivity;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Visual blocks for the built-in "Cloud" palette. Block definitions are
 * registered through the standard custom-block pipeline
 * ({@code BlocksHandler.builtInBlocks}) so the code generator resolves them
 * like any other custom block; rendering is done by
 * {@code ExtraPaletteBlock}'s {@code case -2}.
 *
 * <p>The generated-code templates call the {@code pro.sketchware.cloud}
 * runtime that {@link ConnectorCodegen} writes into every build.</p>
 */
public final class ConnectorBlocks {

    public static final String CLOUD_PALETTE_ID = "-2";
    /** Name shown in Block Manager and the custom-palette drawer. */
    public static final String PALETTE_NAME = "Cloud Connectors";
    private static volatile boolean seeded = false;
    private static final String CLOUD_COLOR = "#00897B";

    private ConnectorBlocks() {
    }

    /** Registers all Cloud blocks in the custom-block data set. */
    public static void registerBlocks(@NonNull ArrayList<HashMap<String, Object>> list) {
        list.addAll(definitions());
    }

    /** The shared Cloud block definitions (built-in registration and file seeding). */
    @NonNull
    public static ArrayList<HashMap<String, Object>> definitions() {
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();
        add(list, "cloudReset", " ", "cloud responses reset",
                "pro.sketchware.cloud.CloudConnectors.reset();");

        add(list, "cloudCall", " ",
                "cloud %m.cloudService %m.httpMethod path %s body %s tag %s",
                "pro.sketchware.cloud.CloudConnectors.call(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s);");

        add(list, "cloudCallThen", "c",
                "cloud %m.cloudService %m.httpMethod path %s body %s tag %s then",
                "pro.sketchware.cloud.CloudConnectors.call(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s, "
                        + "new pro.sketchware.cloud.CloudConnectors.Callback() {\n"
                        + "@Override\n"
                        + "public void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n"
                        + "%6$s\n"
                        + "}\n"
                        + "});");

        add(list, "cloudUpload", " ",
                "cloud %m.cloudService upload file %s to path %s tag %s",
                "pro.sketchware.cloud.CloudConnectors.upload(\"%1$s\", %3$s, %2$s, %4$s);");

        add(list, "cloudUploadThen", "c",
                "cloud %m.cloudService upload file %s to path %s tag %s then",
                "pro.sketchware.cloud.CloudConnectors.upload(\"%1$s\", %3$s, %2$s, %4$s, "
                        + "new pro.sketchware.cloud.CloudConnectors.Callback() {\n"
                        + "@Override\n"
                        + "public void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n"
                        + "%5$s\n"
                        + "}\n"
                        + "});");

        add(list, "cloudResponseOk", "b", "cloud tag %s response ok",
                "pro.sketchware.cloud.CloudConnectors.responseOk(%1$s)");

        add(list, "cloudResponseStatus", "d", "cloud tag %s response status",
                "pro.sketchware.cloud.CloudConnectors.responseStatus(%1$s)");

        add(list, "cloudResponseBody", "s", "cloud tag %s response body",
                "pro.sketchware.cloud.CloudConnectors.responseBody(%1$s)");

        add(list, "cloudResponseError", "s", "cloud tag %s response error",
                "pro.sketchware.cloud.CloudConnectors.responseError(%1$s)");

        add(list, "cloudResponseJson", "s", "cloud tag %s response json %s",
                "pro.sketchware.cloud.CloudConnectors.responseJson(%1$s, %2$s)");

        add(list, "cloudCredential", "s", "cloud %m.cloudService credential %s",
                "pro.sketchware.cloud.SecureCredentials.get(\"%1$s\", %2$s)");

        add(list, "publicApiCall", " ",
                "public api %m.publicApi %m.httpMethod path %s body %s tag %s",
                "pro.sketchware.cloud.CloudConnectors.callPublic(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s, null);");

        add(list, "publicApiCallThen", "c",
                "public api %m.publicApi %m.httpMethod path %s body %s tag %s then",
                "pro.sketchware.cloud.CloudConnectors.callPublic(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s, "
                        + "new pro.sketchware.cloud.CloudConnectors.Callback() {\n"
                        + "@Override\n"
                        + "public void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n"
                        + "%6$s\n"
                        + "}\n"
                        + "});");

        add(list, "publicApiUrl", "s", "public api %m.publicApi url",
                "pro.sketchware.cloud.CloudConnectors.publicApiUrl(\"%1$s\")");
        return list;
    }

    /**
     * Idempotently appends the Cloud blocks to the custom-block JSON files
     * that Block Manager and the custom palettes read
     * ({@code palette.json} / {@code block.json}). The blocks are registered
     * in code as well; this only makes them visible and editable in Block
     * Manager alongside the user's own block packs, under the palette name
     * {@value #PALETTE_NAME}. Existing entries are never modified; on the
     * rare overwrite the previous file is kept as {@code .bak}.
     */
    public static synchronized void seedCustomBlockFiles() {
        if (seeded) {
            return;
        }
        try {
            // Same resolution Block Manager uses (configurable paths)...
            String prefix = pro.sketchware.utility.FileUtil.getExternalStorageDir();
            String configPalette = prefix + mod.hilal.saif.activities.tools.ConfigActivity
                    .getStringSettingValueOrSetAndGet(
                            mod.hilal.saif.activities.tools.ConfigActivity.SETTING_BLOCKMANAGER_DIRECTORY_PALETTE_FILE_PATH,
                            (String) mod.hilal.saif.activities.tools.ConfigActivity.getDefaultValue(
                                    mod.hilal.saif.activities.tools.ConfigActivity.SETTING_BLOCKMANAGER_DIRECTORY_PALETTE_FILE_PATH));
            String configBlocks = prefix + mod.hilal.saif.activities.tools.ConfigActivity
                    .getStringSettingValueOrSetAndGet(
                            mod.hilal.saif.activities.tools.ConfigActivity.SETTING_BLOCKMANAGER_DIRECTORY_BLOCK_FILE_PATH,
                            (String) mod.hilal.saif.activities.tools.ConfigActivity.getDefaultValue(
                                    mod.hilal.saif.activities.tools.ConfigActivity.SETTING_BLOCKMANAGER_DIRECTORY_BLOCK_FILE_PATH));
            seedPair(configPalette, configBlocks);

            // ...plus the hard-coded pair the editor pipeline reads, when different.
            String fixedPalette = dev.aldi.sayuti.block.ExtraBlockFile.EXTRA_BLOCKS_PALETTE_FILE.getAbsolutePath();
            String fixedBlocks = dev.aldi.sayuti.block.ExtraBlockFile.EXTRA_BLOCKS_DATA_FILE.getAbsolutePath();
            if (!fixedPalette.equals(configPalette) || !fixedBlocks.equals(configBlocks)) {
                seedPair(fixedPalette, fixedBlocks);
            }
        } catch (Throwable ignored) {
            // Seeding is best-effort; the built-in registration still works.
        } finally {
            seeded = true;
        }
    }

    private static void seedPair(@NonNull String palettePath, @NonNull String blocksPath) {
        String blocksRaw = pro.sketchware.utility.FileUtil.isExistFile(blocksPath)
                ? pro.sketchware.utility.FileUtil.readFile(blocksPath) : "";
        // Cheap idempotency guard: skip entirely when already seeded.
        if (blocksRaw.contains("\"cloudCall\"")) {
            return;
        }
        String paletteRaw = pro.sketchware.utility.FileUtil.isExistFile(palettePath)
                ? pro.sketchware.utility.FileUtil.readFile(palettePath) : "";

        com.google.gson.Gson gson = new com.google.gson.Gson();
        java.util.ArrayList<HashMap<String, Object>> palettes =
                paletteRaw.isEmpty() ? new ArrayList<>()
                        : gson.fromJson(paletteRaw, mod.hey.studios.util.Helper.TYPE_MAP_LIST);
        if (palettes == null) {
            palettes = new ArrayList<>();
        }
        int position = -1;
        for (int i = 0; i < palettes.size(); i++) {
            Object name = palettes.get(i).get("name");
            if (name != null && PALETTE_NAME.equals(name.toString())) {
                position = i;
                break;
            }
        }
        if (position == -1) {
            HashMap<String, Object> palette = new HashMap<>();
            palette.put("name", PALETTE_NAME);
            palette.put("color", CLOUD_COLOR);
            palettes.add(palette);
            position = palettes.size() - 1;
        }
        // Palette rows are indexed from 9 in Block Manager and the editors.
        String paletteIndex = String.valueOf(position + 9);

        java.util.ArrayList<HashMap<String, Object>> blocks =
                blocksRaw.isEmpty() ? new ArrayList<>()
                        : gson.fromJson(blocksRaw, mod.hey.studios.util.Helper.TYPE_MAP_LIST);
        if (blocks == null) {
            blocks = new ArrayList<>();
        }
        for (HashMap<String, Object> definition : definitions()) {
            boolean exists = false;
            for (HashMap<String, Object> existing : blocks) {
                Object name = existing.get("name");
                if (name != null && name.toString().equals(definition.get("name"))) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                definition.put("palette", paletteIndex);
                blocks.add(definition);
            }
        }

        if (!blocksRaw.isEmpty()) {
            pro.sketchware.utility.FileUtil.writeFile(blocksPath + ".bak", blocksRaw);
        }
        if (!paletteRaw.isEmpty()) {
            pro.sketchware.utility.FileUtil.writeFile(palettePath + ".bak", paletteRaw);
        }
        pro.sketchware.utility.FileUtil.writeFile(blocksPath, gson.toJson(blocks));
        pro.sketchware.utility.FileUtil.writeFile(palettePath, gson.toJson(palettes));
    }

    private static void add(@NonNull ArrayList<HashMap<String, Object>> list,
                            @NonNull String name,
                            @NonNull String type,
                            @NonNull String spec,
                            @NonNull String code) {
        HashMap<String, Object> block = new HashMap<>();
        block.put("name", name);
        block.put("type", type);
        block.put("typeName", "");
        block.put("code", code);
        block.put("color", CLOUD_COLOR);
        block.put("palette", CLOUD_PALETTE_ID);
        block.put("spec", spec);
        list.add(block);
    }

    /** Renders the Cloud palette in the Logic Editor. */
    public static void render(@NonNull LogicEditorActivity logicEditor) {
        logicEditor.a("Cloud Connectors", 0xff00897B);
        logicEditor.a("", " ", "", "cloudCall");
        logicEditor.a("", "c", "", "cloudCallThen");
        logicEditor.a("", " ", "", "cloudUpload");
        logicEditor.a("", "c", "", "cloudUploadThen");
        logicEditor.a("Responses", 0xff00897B);
        logicEditor.a("", "b", "", "cloudResponseOk");
        logicEditor.a("", "d", "", "cloudResponseStatus");
        logicEditor.a("", "s", "", "cloudResponseBody");
        logicEditor.a("", "s", "", "cloudResponseError");
        logicEditor.a("", "s", "", "cloudResponseJson");
        logicEditor.a("", " ", "", "cloudReset");
        logicEditor.a("Credentials", 0xff00897B);
        logicEditor.a("", "s", "", "cloudCredential");
        logicEditor.a("Public APIs", 0xff00897B);
        logicEditor.a("", " ", "", "publicApiCall");
        logicEditor.a("", "c", "", "publicApiCallThen");
        logicEditor.a("", "s", "", "publicApiUrl");
    }
}
