package pro.sketchware.connectors;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.besome.sketch.beans.ComponentBean;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import pro.sketchware.R;

/**
 * Built-in component types for the Cloud Connectors, surfaced in the
 * "Add component" sheet through the {@code ComponentsHandler} extension
 * points. Each enabled connector can be added to a screen as a typed
 * {@code CloudClient} component instance, initialized with its connector id.
 */
public final class ConnectorComponents {

    /** Connector component ids start here, far above custom component ids. */
    public static final int BASE_ID = 10000;

    /** The generated runtime instance class used for all connector components. */
    public static final String CLIENT_CLASS = "pro.sketchware.cloud.CloudClient";

    private ConnectorComponents() {
    }

    public static boolean isConnectorComponentId(int id) {
        return byComponentId(id) != null;
    }

    @Nullable
    public static ConnectorCatalog.Connector byComponentId(int id) {
        int index = id - BASE_ID;
        List<ConnectorCatalog.Connector> all = ConnectorCatalog.getAll();
        if (index < 0 || index >= all.size()) return null;
        return all.get(index);
    }

    @Nullable
    public static ConnectorCatalog.Connector byTypeName(@Nullable String typeName) {
        if (typeName == null || !typeName.startsWith("Cloud")) return null;
        for (ConnectorCatalog.Connector connector : ConnectorCatalog.getAll()) {
            if (typeNamesMatch(typeName, connector)) return connector;
        }
        return null;
    }

    public static int componentIdOf(@NonNull ConnectorCatalog.Connector connector) {
        return BASE_ID + ConnectorCatalog.getAll().indexOf(connector);
    }

    @NonNull
    public static String typeNameOf(@NonNull ConnectorCatalog.Connector connector) {
        StringBuilder sb = new StringBuilder("Cloud");
        for (String part : connector.id.split("_")) {
            if (!part.isEmpty()) {
                sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return sb.toString();
    }

    private static boolean typeNamesMatch(@NonNull String typeName, @NonNull ConnectorCatalog.Connector connector) {
        return typeNameOf(connector).equals(typeName);
    }

    // ------------------------------------------------------------------
    // ComponentsHandler delegation surface
    // ------------------------------------------------------------------

    public static int idByName(@Nullable String name) {
        ConnectorCatalog.Connector connector = byTypeName(name);
        return connector == null ? -1 : componentIdOf(connector);
    }

    @Nullable
    public static String typeNameById(int id) {
        ConnectorCatalog.Connector connector = byComponentId(id);
        return connector == null ? null : typeNameOf(connector);
    }

    @Nullable
    public static String displayNameById(int id) {
        ConnectorCatalog.Connector connector = byComponentId(id);
        return connector == null ? null : connector.name;
    }

    public static int iconById(int id) {
        ConnectorCatalog.Connector connector = byComponentId(id);
        if (connector == null) return R.drawable.color_new_96;
        return switch (connector.category) {
            case ConnectorCatalog.CATEGORY_STORAGE -> R.drawable.ic_mtrl_firebase_storage;
            case ConnectorCatalog.CATEGORY_MESSAGING, ConnectorCatalog.CATEGORY_EMAIL ->
                    R.drawable.ic_mtrl_sms_check;
            default -> R.drawable.ic_mtrl_firebase_cloud;
        };
    }

    @Nullable
    public static String descriptionById(int id) {
        ConnectorCatalog.Connector connector = byComponentId(id);
        return connector == null ? null : connector.description;
    }

    @Nullable
    public static String docsById(int id) {
        ConnectorCatalog.Connector connector = byComponentId(id);
        return connector == null ? null : connector.docsUrl;
    }

    @Nullable
    public static String buildClassById(int id) {
        ConnectorCatalog.Connector connector = byComponentId(id);
        return connector == null ? null : CLIENT_CLASS;
    }

    @Nullable
    public static String varNameByTypeName(@Nullable String typeName) {
        return byTypeName(typeName) == null ? null : CLIENT_CLASS;
    }

    @Nullable
    public static String classByTypeName(@Nullable String typeName) {
        return byTypeName(typeName) == null ? null : CLIENT_CLASS;
    }

    /** Initialization code executed in {@code _initialize(Bundle)}. */
    @Nullable
    public static String defineExtraVarByTypeName(@Nullable String typeName, @NonNull String varName) {
        ConnectorCatalog.Connector connector = byTypeName(typeName);
        if (connector == null) return null;
        return varName + " = new " + CLIENT_CLASS + "(\"" + connector.id + "\");";
    }

    /** Additional field declarations; connector components need none. */
    @Nullable
    public static String extraVarByTypeName(@Nullable String typeName, @NonNull String code) {
        return byTypeName(typeName) == null ? null : code;
    }

    public static void addImportsByTypeName(@Nullable String typeName, @NonNull List<String> imports) {
        if (byTypeName(typeName) != null && !imports.contains(CLIENT_CLASS)) {
            imports.add(CLIENT_CLASS);
        }
    }

    /** Adds every connector as an available component in the picker sheet. */
    public static void addAll(@NonNull ArrayList<ComponentBean> list) {
        for (ConnectorCatalog.Connector connector : ConnectorCatalog.getAll()) {
            list.add(new ComponentBean(componentIdOf(connector)));
        }
    }

    /** Mirrors {@code ComponentsHandler} for direct lookups from dialogs. */
    @NonNull
    public static HashMap<String, Object> asComponentMap(@NonNull ConnectorCatalog.Connector connector) {
        HashMap<String, Object> map = new HashMap<>();
        map.put("id", String.valueOf(componentIdOf(connector)));
        map.put("name", connector.name);
        map.put("typeName", typeNameOf(connector));
        map.put("description", connector.description);
        map.put("url", connector.docsUrl == null ? "" : connector.docsUrl);
        map.put("buildClass", CLIENT_CLASS);
        map.put("class", CLIENT_CLASS);
        map.put("varName", CLIENT_CLASS);
        return map;
    }
}
