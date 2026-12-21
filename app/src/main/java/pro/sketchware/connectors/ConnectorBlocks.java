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
        add(list, "cloudReset", " ",
                "cloud responses reset",
                "CloudConnectors.reset();");

        add(list, "cloudCall", " ",
                "cloud %m.cloudService %m.httpMethod path %s body %s tag %s",
                "CloudConnectors.call(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s);");

        add(list, "cloudCallThen", "c",
                "cloud %m.cloudService %m.httpMethod path %s body %s tag %s then",
                "CloudConnectors.call(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s, new CloudConnectors.Callback() {\n@Override\npublic void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n%6$s\n}\n});");

        add(list, "cloudCallHeaders", " ",
                "cloud %m.cloudService %m.httpMethod path %s headers %s body %s tag %s",
                "CloudConnectors.callWithHeaders(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s, %6$s);");

        add(list, "cloudCallHeadersThen", "c",
                "cloud %m.cloudService %m.httpMethod path %s headers %s body %s tag %s then",
                "CloudConnectors.callWithHeaders(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s, %6$s, new CloudConnectors.Callback() {\n@Override\npublic void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n%7$s\n}\n});");

        add(list, "cloudUpload", " ",
                "cloud %m.cloudService upload file %s to path %s tag %s",
                "CloudConnectors.upload(\"%1$s\", %3$s, %2$s, %4$s);");

        add(list, "cloudUploadThen", "c",
                "cloud %m.cloudService upload file %s to path %s tag %s then",
                "CloudConnectors.upload(\"%1$s\", %3$s, %2$s, %4$s, new CloudConnectors.Callback() {\n@Override\npublic void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n%5$s\n}\n});");

        add(list, "cloudDownload", " ",
                "cloud %m.cloudService download path %s to file %s tag %s",
                "CloudConnectors.download(\"%1$s\", %2$s, %3$s, %4$s);");

        add(list, "cloudDownloadThen", "c",
                "cloud %m.cloudService download path %s to file %s tag %s then",
                "CloudConnectors.download(\"%1$s\", %2$s, %3$s, %4$s, new CloudConnectors.Callback() {\n@Override\npublic void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n%5$s\n}\n});");

        add(list, "cloudResponseOk", "b",
                "cloud tag %s response ok",
                "CloudConnectors.responseOk(%1$s)");

        add(list, "cloudResponseStatus", "d",
                "cloud tag %s response status",
                "CloudConnectors.responseStatus(%1$s)");

        add(list, "cloudResponseBody", "s",
                "cloud tag %s response body",
                "CloudConnectors.responseBody(%1$s)");

        add(list, "cloudResponseError", "s",
                "cloud tag %s response error",
                "CloudConnectors.responseError(%1$s)");

        add(list, "cloudResponseJson", "s",
                "cloud tag %s response json %s",
                "CloudConnectors.responseJson(%1$s, %2$s)");

        add(list, "cloudResponseHeader", "s",
                "cloud tag %s response header %s",
                "CloudConnectors.responseHeader(%1$s, %2$s)");

        add(list, "cloudUrl", "s",
                "cloud %m.cloudService url of path %s",
                "CloudConnectors.url(\"%1$s\", %2$s)");

        add(list, "cloudRootUrl", "s",
                "cloud %m.cloudService root url of path %s",
                "CloudConnectors.serviceUrl(\"%1$s\", %2$s)");

        add(list, "cloudJsonGet", "s",
                "json %s value at path %s",
                "CloudConnectors.jsonAt(%1$s, %2$s)");

        add(list, "cloudUrlEncode", "s",
                "url encode %s",
                "CloudConnectors.urlEncode(%1$s)");

        add(list, "cloudCredential", "s",
                "cloud %m.cloudService credential %s",
                "pro.sketchware.cloud.SecureCredentials.get(\"%1$s\", %2$s)");

        add(list, "publicApiCall", " ",
                "public api %m.publicApi %m.httpMethod path %s body %s tag %s",
                "CloudConnectors.callPublic(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s, null);");

        add(list, "publicApiCallThen", "c",
                "public api %m.publicApi %m.httpMethod path %s body %s tag %s then",
                "CloudConnectors.callPublic(\"%1$s\", \"%2$s\", %3$s, %4$s, %5$s, new CloudConnectors.Callback() {\n@Override\npublic void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n%6$s\n}\n});");

        add(list, "publicApiGet", " ",
                "public api GET %m.publicApi path %s tag %s",
                "CloudConnectors.callPublic(\"%1$s\", \"GET\", %2$s, null, %3$s, null);");

        add(list, "publicApiGetThen", "c",
                "public api GET %m.publicApi path %s tag %s then",
                "CloudConnectors.callPublic(\"%1$s\", \"GET\", %2$s, null, %3$s, new CloudConnectors.Callback() {\n@Override\npublic void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n%4$s\n}\n});");

        add(list, "publicApiPost", " ",
                "public api POST %m.publicApi path %s body %s tag %s",
                "CloudConnectors.callPublic(\"%1$s\", \"POST\", %2$s, %3$s, %4$s, null);");

        add(list, "publicApiPostThen", "c",
                "public api POST %m.publicApi path %s body %s tag %s then",
                "CloudConnectors.callPublic(\"%1$s\", \"POST\", %2$s, %3$s, %4$s, new CloudConnectors.Callback() {\n@Override\npublic void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n%5$s\n}\n});");

        add(list, "publicApiDownload", " ",
                "public api download %m.publicApi path %s to file %s tag %s",
                "CloudConnectors.downloadPublic(\"%1$s\", %2$s, %3$s, %4$s);");

        add(list, "publicApiUrl", "s",
                "public api %m.publicApi url",
                "CloudConnectors.publicApiUrl(\"%1$s\")");

        add(list, "publicApiUrlPath", "s",
                "public api %m.publicApi url of path %s",
                "(CloudConnectors.publicApiUrl(\"%1$s\") + %2$s)");

        add(list, "supabaseSignUp", " ",
                "supabase sign up email %s password %s tag %s",
                "CloudConnectors.call(\"supabase\", \"POST\", CloudConnectors.serviceUrl(\"supabase\", \"/auth/v1/signup\"), CloudConnectors.jsonOf(\"email\", %1$s, \"password\", %2$s), %3$s);");

        add(list, "supabaseSignIn", " ",
                "supabase sign in email %s password %s tag %s",
                "CloudConnectors.call(\"supabase\", \"POST\", CloudConnectors.serviceUrl(\"supabase\", \"/auth/v1/token?grant_type=password\"), CloudConnectors.jsonOf(\"email\", %1$s, \"password\", %2$s), %3$s);");

        add(list, "supabaseInsert", " ",
                "supabase insert into table %s values %s tag %s",
                "CloudConnectors.call(\"supabase\", \"POST\", \"/\" + %1$s, %2$s, %3$s);");

        add(list, "supabaseSelect", " ",
                "supabase select from table %s where %s tag %s",
                "CloudConnectors.call(\"supabase\", \"GET\", \"/\" + %1$s + (%2$s == null || %2$s.isEmpty() ? \"\" : \"?\" + %2$s), null, %3$s);");

        add(list, "supabaseUpdate", " ",
                "supabase update table %s set %s where %s tag %s",
                "CloudConnectors.call(\"supabase\", \"PATCH\", \"/\" + %1$s + (%3$s == null || %3$s.isEmpty() ? \"\" : \"?\" + %3$s), %2$s, %4$s);");

        add(list, "supabaseDelete", " ",
                "supabase delete from table %s where %s tag %s",
                "CloudConnectors.call(\"supabase\", \"DELETE\", \"/\" + %1$s + (%2$s == null || %2$s.isEmpty() ? \"\" : \"?\" + %2$s), null, %3$s);");

        add(list, "supabaseRpc", " ",
                "supabase call function %s with %s tag %s",
                "CloudConnectors.call(\"supabase\", \"POST\", \"/rpc/\" + %1$s, %2$s, %3$s);");

        add(list, "supabaseUpload", " ",
                "supabase upload file %s to bucket %s path %s tag %s",
                "CloudConnectors.upload(\"supabase\", CloudConnectors.serviceUrl(\"supabase\", \"/storage/v1/object/\" + %2$s + \"/\" + %3$s), %1$s, %4$s);");

        add(list, "supabasePublicUrl", "s",
                "supabase public url bucket %s path %s",
                "CloudConnectors.serviceUrl(\"supabase\", \"/storage/v1/object/public/\" + %1$s + \"/\" + %2$s)");

        add(list, "appwriteCreateAccount", " ",
                "appwrite create account email %s password %s name %s tag %s",
                "CloudConnectors.call(\"appwrite\", \"POST\", \"/account\", CloudConnectors.jsonOf(\"email\", %1$s, \"password\", %2$s, \"name\", %3$s), %4$s);");

        add(list, "appwriteSignIn", " ",
                "appwrite sign in email %s password %s tag %s",
                "CloudConnectors.call(\"appwrite\", \"POST\", \"/account/sessions\", CloudConnectors.jsonOf(\"email\", %1$s, \"password\", %2$s), %3$s);");

        add(list, "appwriteListDocs", " ",
                "appwrite list documents database %s collection %s queries %s tag %s",
                "CloudConnectors.call(\"appwrite\", \"GET\", \"/databases/\" + %1$s + \"/collections/\" + %2$s + \"/documents\" + (%3$s == null || %3$s.isEmpty() ? \"\" : \"?\" + %3$s), null, %4$s);");

        add(list, "appwriteCreateDoc", " ",
                "appwrite create document database %s collection %s data %s tag %s",
                "CloudConnectors.call(\"appwrite\", \"POST\", \"/databases/\" + %1$s + \"/collections/\" + %2$s + \"/documents\", CloudConnectors.jsonOf(\"data\", %3$s), %4$s);");

        add(list, "appwriteUpdateDoc", " ",
                "appwrite update document %s database %s collection %s data %s tag %s",
                "CloudConnectors.call(\"appwrite\", \"PATCH\", \"/databases/\" + %2$s + \"/collections/\" + %3$s + \"/documents/\" + %1$s, CloudConnectors.jsonOf(\"data\", %4$s), %5$s);");

        add(list, "appwriteDeleteDoc", " ",
                "appwrite delete document %s database %s collection %s tag %s",
                "CloudConnectors.call(\"appwrite\", \"DELETE\", \"/databases/\" + %2$s + \"/collections/\" + %3$s + \"/documents/\" + %1$s, null, %4$s);");

        add(list, "appwriteUpload", " ",
                "appwrite upload file %s to bucket %s tag %s",
                "CloudConnectors.upload(\"appwrite\", \"/storage/buckets/\" + %2$s + \"/files\", %1$s, %3$s);");

        add(list, "firestoreGet", " ",
                "firestore get project %s document path %s key %s tag %s",
                "CloudConnectors.callUrl(\"\", \"GET\", \"https://firestore.googleapis.com/v1/projects/\" + %1$s + \"/databases/(default)/documents/\" + %2$s + \"?key=\" + %3$s, null, null, %4$s, null);");

        add(list, "firestoreSet", " ",
                "firestore set project %s document path %s body %s key %s tag %s",
                "CloudConnectors.callUrl(\"\", \"PATCH\", \"https://firestore.googleapis.com/v1/projects/\" + %1$s + \"/databases/(default)/documents/\" + %2$s + \"?key=\" + %4$s, %3$s, null, %5$s, null);");

        add(list, "firestoreDelete", " ",
                "firestore delete project %s document path %s key %s tag %s",
                "CloudConnectors.callUrl(\"\", \"DELETE\", \"https://firestore.googleapis.com/v1/projects/\" + %1$s + \"/databases/(default)/documents/\" + %2$s + \"?key=\" + %3$s, null, null, %4$s, null);");

        add(list, "firestoreQuery", " ",
                "firestore query project %s collection %s body %s key %s tag %s",
                "CloudConnectors.callUrl(\"\", \"POST\", \"https://firestore.googleapis.com/v1/projects/\" + %1$s + \"/databases/(default)/documents/\" + %2$s + \":runQuery?key=\" + %4$s, %3$s, null, %5$s, null);");

        add(list, "githubGetFile", " ",
                "github get file %s from repo %s ref %s tag %s",
                "CloudConnectors.call(\"github\", \"GET\", \"/repos/\" + %2$s + \"/contents/\" + %1$s + (%3$s == null || %3$s.isEmpty() ? \"\" : \"?ref=\" + %3$s), null, %4$s);");

        add(list, "githubListIssues", " ",
                "github list issues repo %s state %s tag %s",
                "CloudConnectors.call(\"github\", \"GET\", \"/repos/\" + %1$s + \"/issues?state=\" + %2$s, null, %3$s);");

        add(list, "githubCreateIssue", " ",
                "github create issue repo %s title %s body %s tag %s",
                "CloudConnectors.call(\"github\", \"POST\", \"/repos/\" + %1$s + \"/issues\", CloudConnectors.jsonOf(\"title\", %2$s, \"body\", %3$s), %4$s);");

        add(list, "githubUser", " ",
                "github user %s tag %s",
                "CloudConnectors.call(\"github\", \"GET\", \"/users/\" + %1$s, null, %2$s);");

        add(list, "pbAuth", " ",
                "pocketbase sign in collection %s identity %s password %s tag %s",
                "CloudConnectors.call(\"pocketbase\", \"POST\", \"/collections/\" + %1$s + \"/auth-with-password\", CloudConnectors.jsonOf(\"identity\", %2$s, \"password\", %3$s), %4$s);");

        add(list, "pbList", " ",
                "pocketbase list collection %s filter %s tag %s",
                "CloudConnectors.call(\"pocketbase\", \"GET\", \"/collections/\" + %1$s + \"/records\" + (%2$s == null || %2$s.isEmpty() ? \"\" : \"?filter=\" + %2$s), null, %3$s);");

        add(list, "pbCreate", " ",
                "pocketbase create in collection %s data %s tag %s",
                "CloudConnectors.call(\"pocketbase\", \"POST\", \"/collections/\" + %1$s + \"/records\", %2$s, %3$s);");

        add(list, "pbUpdate", " ",
                "pocketbase update record %s in collection %s data %s tag %s",
                "CloudConnectors.call(\"pocketbase\", \"PATCH\", \"/collections/\" + %2$s + \"/records/\" + %1$s, %3$s, %4$s);");

        add(list, "pbDelete", " ",
                "pocketbase delete record %s in collection %s tag %s",
                "CloudConnectors.call(\"pocketbase\", \"DELETE\", \"/collections/\" + %2$s + \"/records/\" + %1$s, null, %3$s);");

        add(list, "httpCallUrl", " ",
                "http %m.httpMethod url %s body %s tag %s",
                "CloudConnectors.callUrl(\"\", \"%1$s\", %2$s, %3$s, null, %4$s, null);");

        add(list, "httpCallUrlThen", "c",
                "http %m.httpMethod url %s body %s tag %s then",
                "CloudConnectors.callUrl(\"\", \"%1$s\", %2$s, %3$s, null, %4$s, new CloudConnectors.Callback() {\n@Override\npublic void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n%5$s\n}\n});");

        add(list, "httpCallUrlHeaders", " ",
                "http %m.httpMethod url %s headers %s body %s tag %s",
                "CloudConnectors.callUrl(\"\", \"%1$s\", %2$s, %4$s, %3$s, %5$s, null);");

        add(list, "httpCallUrlHeadersThen", "c",
                "http %m.httpMethod url %s headers %s body %s tag %s then",
                "CloudConnectors.callUrl(\"\", \"%1$s\", %2$s, %4$s, %3$s, %5$s, new CloudConnectors.Callback() {\n@Override\npublic void done(String _tag, int _status, boolean _ok, String _body, String _error) {\n%6$s\n}\n});");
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
        // Cheap idempotency guard: skip entirely when every block is present.
        boolean complete = true;
        for (HashMap<String, Object> definition : definitions()) {
            if (!blocksRaw.contains("\"" + definition.get("name") + "\"")) {
                complete = false;
                break;
            }
        }
        if (complete) {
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
        logicEditor.a("REST calls", 0xff00897B);
        logicEditor.a("", " ", "", "cloudCall");
        logicEditor.a("", "c", "", "cloudCallThen");
        logicEditor.a("", " ", "", "cloudCallHeaders");
        logicEditor.a("", "c", "", "cloudCallHeadersThen");
        logicEditor.a("", " ", "", "cloudUpload");
        logicEditor.a("", "c", "", "cloudUploadThen");
        logicEditor.a("", " ", "", "cloudDownload");
        logicEditor.a("", "c", "", "cloudDownloadThen");
        logicEditor.a("Responses", 0xff00897B);
        logicEditor.a("", "b", "", "cloudResponseOk");
        logicEditor.a("", "d", "", "cloudResponseStatus");
        logicEditor.a("", "s", "", "cloudResponseBody");
        logicEditor.a("", "s", "", "cloudResponseError");
        logicEditor.a("", "s", "", "cloudResponseJson");
        logicEditor.a("", "s", "", "cloudResponseHeader");
        logicEditor.a("", " ", "", "cloudReset");
        logicEditor.a("URLs, data & credentials", 0xff00897B);
        logicEditor.a("", "s", "", "cloudUrl");
        logicEditor.a("", "s", "", "cloudRootUrl");
        logicEditor.a("", "s", "", "cloudJsonGet");
        logicEditor.a("", "s", "", "cloudUrlEncode");
        logicEditor.a("", "s", "", "cloudCredential");
        logicEditor.a("Public APIs", 0xff00897B);
        logicEditor.a("", " ", "", "publicApiCall");
        logicEditor.a("", "c", "", "publicApiCallThen");
        logicEditor.a("", " ", "", "publicApiGet");
        logicEditor.a("", "c", "", "publicApiGetThen");
        logicEditor.a("", " ", "", "publicApiPost");
        logicEditor.a("", "c", "", "publicApiPostThen");
        logicEditor.a("", " ", "", "publicApiDownload");
        logicEditor.a("", "s", "", "publicApiUrl");
        logicEditor.a("", "s", "", "publicApiUrlPath");
        logicEditor.a("Supabase", 0xff00897B);
        logicEditor.a("", " ", "", "supabaseSignUp");
        logicEditor.a("", " ", "", "supabaseSignIn");
        logicEditor.a("", " ", "", "supabaseInsert");
        logicEditor.a("", " ", "", "supabaseSelect");
        logicEditor.a("", " ", "", "supabaseUpdate");
        logicEditor.a("", " ", "", "supabaseDelete");
        logicEditor.a("", " ", "", "supabaseRpc");
        logicEditor.a("", " ", "", "supabaseUpload");
        logicEditor.a("", "s", "", "supabasePublicUrl");
        logicEditor.a("Appwrite", 0xff00897B);
        logicEditor.a("", " ", "", "appwriteCreateAccount");
        logicEditor.a("", " ", "", "appwriteSignIn");
        logicEditor.a("", " ", "", "appwriteListDocs");
        logicEditor.a("", " ", "", "appwriteCreateDoc");
        logicEditor.a("", " ", "", "appwriteUpdateDoc");
        logicEditor.a("", " ", "", "appwriteDeleteDoc");
        logicEditor.a("", " ", "", "appwriteUpload");
        logicEditor.a("Firebase", 0xff00897B);
        logicEditor.a("", " ", "", "firestoreGet");
        logicEditor.a("", " ", "", "firestoreSet");
        logicEditor.a("", " ", "", "firestoreDelete");
        logicEditor.a("", " ", "", "firestoreQuery");
        logicEditor.a("GitHub", 0xff00897B);
        logicEditor.a("", " ", "", "githubGetFile");
        logicEditor.a("", " ", "", "githubListIssues");
        logicEditor.a("", " ", "", "githubCreateIssue");
        logicEditor.a("", " ", "", "githubUser");
        logicEditor.a("Pocketbase", 0xff00897B);
        logicEditor.a("", " ", "", "pbAuth");
        logicEditor.a("", " ", "", "pbList");
        logicEditor.a("", " ", "", "pbCreate");
        logicEditor.a("", " ", "", "pbUpdate");
        logicEditor.a("", " ", "", "pbDelete");
        logicEditor.a("Any HTTP URL", 0xff00897B);
        logicEditor.a("", " ", "", "httpCallUrl");
        logicEditor.a("", "c", "", "httpCallUrlThen");
        logicEditor.a("", " ", "", "httpCallUrlHeaders");
        logicEditor.a("", "c", "", "httpCallUrlHeadersThen");
    }
}
