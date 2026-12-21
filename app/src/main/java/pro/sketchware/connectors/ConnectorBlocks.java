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
    private static final String CLOUD_COLOR = "#00897B";

    private ConnectorBlocks() {
    }

    /** Registers all Cloud blocks in the custom-block data set. */
    public static void registerBlocks(@NonNull ArrayList<HashMap<String, Object>> list) {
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
