package pro.sketchware.connectors;

import androidx.annotation.NonNull;

import com.google.gson.Gson;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import pro.sketchware.SketchApplication;
import pro.sketchware.utility.FileUtil;

/**
 * Seeds the bundled block packs (assets/blockpacks/*.json) into the
 * custom-block files that Block Manager and the logic editor read
 * ({@code palette.json} / {@code block.json}). The merge is idempotent and
 * append-only: existing palettes and blocks are never modified or removed,
 * only missing palettes/blocks are added, and the previous files are kept as
 * {@code .bak} before the first write.
 */
public final class BlockPackSeeder {

    private static volatile boolean seeded = false;

    private BlockPackSeeder() {
    }

    /** Runs every seeding step. Safe to call repeatedly and from any thread. */
    public static synchronized void seedEverything() {
        ConnectorBlocks.seedCustomBlockFiles();
        if (seeded) {
            return;
        }
        try {
            seedAssetPacks();
            ComponentEventSeeder.seedComponentEvents();
        } catch (Throwable ignored) {
            // Best-effort: the built-in Cloud blocks still work without seeding.
        } finally {
            seeded = true;
        }
    }

    private static void seedAssetPacks() throws Exception {
        String[] packs = SketchApplication.getContext().getAssets().list("blockpacks");
        if (packs == null) {
            return;
        }
        String prefix = FileUtil.getExternalStorageDir();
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

        for (String pack : packs) {
            if (!pack.endsWith(".json")) {
                continue;
            }
            String json = readAsset("blockpacks/" + pack);
            if (json != null && !json.isEmpty()) {
                seedPair(configPalette, configBlocks, json);
            }
        }
    }

    private static String readAsset(String path) throws Exception {
        try (InputStream in = SketchApplication.getContext().getAssets().open(path)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Merges one pack file into a pair of custom-block files.
     *
     * <p>Pack schema: {@code {"palettes": [{"name": "...", "color": "#...",
     * "blocks": [{"type": "h", "spec": "Header"} |
     * {"name": "...", "type": " ", "spec": "...", "code": "..."}]}]}}</p>
     */
    @SuppressWarnings("unchecked")
    private static void seedPair(@NonNull String palettePath, @NonNull String blocksPath,
                                 @NonNull String packJson) {
        String blocksRaw = FileUtil.isExistFile(blocksPath) ? FileUtil.readFile(blocksPath) : "";
        String paletteRaw = FileUtil.isExistFile(palettePath) ? FileUtil.readFile(palettePath) : "";

        Gson gson = new Gson();
        Map<String, Object> pack = gson.fromJson(packJson, Map.class);
        List<Map<String, Object>> palettes =
                pack == null ? null : (List<Map<String, Object>>) pack.get("palettes");
        if (palettes == null) {
            return;
        }

        ArrayList<HashMap<String, Object>> filePalettes =
                paletteRaw.isEmpty() ? new ArrayList<>()
                        : gson.fromJson(paletteRaw, new com.google.gson.reflect.TypeToken<
                        ArrayList<HashMap<String, Object>>>() { }.getType());
        if (filePalettes == null) {
            filePalettes = new ArrayList<>();
        }
        ArrayList<HashMap<String, Object>> fileBlocks =
                blocksRaw.isEmpty() ? new ArrayList<>()
                        : gson.fromJson(blocksRaw, new com.google.gson.reflect.TypeToken<
                        ArrayList<HashMap<String, Object>>>() { }.getType());
        if (fileBlocks == null) {
            fileBlocks = new ArrayList<>();
        }

        boolean changed = false;
        int headerCounter = 0;
        for (Map<String, Object> palette : palettes) {
            String name = String.valueOf(palette.get("name"));
            int position = -1;
            for (int i = 0; i < filePalettes.size(); i++) {
                if (name.equals(String.valueOf(filePalettes.get(i).get("name")))) {
                    position = i;
                    break;
                }
            }
            if (position == -1) {
                HashMap<String, Object> entry = new HashMap<>();
                entry.put("name", name);
                entry.put("color", String.valueOf(palette.get("color")));
                filePalettes.add(entry);
                position = filePalettes.size() - 1;
                changed = true;
            }
            String paletteIndex = String.valueOf(position + 9);

            List<Map<String, Object>> blocks =
                    (List<Map<String, Object>>) palette.get("blocks");
            if (blocks == null) {
                continue;
            }
            for (Map<String, Object> block : blocks) {
                String blockName = block.get("name") == null
                        ? null : String.valueOf(block.get("name"));
                String type = String.valueOf(block.get("type"));
                if ("h".equals(type)) {
                    if (blockName == null) {
                        blockName = "_h" + (headerCounter++);
                    }
                } else if (blockName == null || blockName.isEmpty()) {
                    continue;
                }
                if (containsBlock(fileBlocks, blockName)) {
                    continue;
                }
                HashMap<String, Object> entry = new HashMap<>();
                entry.put("name", blockName);
                entry.put("type", type);
                entry.put("typeName", "");
                entry.put("code", block.get("code") == null ? "" : String.valueOf(block.get("code")));
                entry.put("color", String.valueOf(palette.get("color")));
                entry.put("spec", block.get("spec") == null ? "" : String.valueOf(block.get("spec")));
                entry.put("palette", paletteIndex);
                fileBlocks.add(entry);
                changed = true;
            }
        }

        if (!changed) {
            return;
        }
        if (!blocksRaw.isEmpty() && !FileUtil.isExistFile(blocksPath + ".bak")) {
            FileUtil.writeFile(blocksPath + ".bak", blocksRaw);
        }
        if (!paletteRaw.isEmpty() && !FileUtil.isExistFile(palettePath + ".bak")) {
            FileUtil.writeFile(palettePath + ".bak", paletteRaw);
        }
        FileUtil.writeFile(blocksPath, gson.toJson(fileBlocks));
        FileUtil.writeFile(palettePath, gson.toJson(filePalettes));
    }

    private static boolean containsBlock(@NonNull List<HashMap<String, Object>> blocks,
                                         @NonNull String name) {
        for (HashMap<String, Object> block : blocks) {
            Object existing = block.get("name");
            if (existing != null && name.equals(String.valueOf(existing))) {
                return true;
            }
        }
        return false;
    }
}
