package pro.sketchware.connectors;

import androidx.annotation.NonNull;

import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import mod.hey.studios.util.Helper;
import mod.hilal.saif.events.EventsHandler;
import pro.sketchware.utility.FileUtil;

/**
 * Seeds the custom-events and custom-listeners registries with the response
 * events for every Cloud Connector component. Each connector component
 * (CloudStripe, CloudTelegramBot, CloudNowpayments, ...) gains two events:
 * {@code on<Name>Success} and {@code on<Name>Error}, wired to the generated
 * {@code CloudClient} success/error listeners. Appends only — entries created
 * by the user in the Events Manager are never touched.
 */
public final class ComponentEventSeeder {

    /** Old-style drawable id of ic_mtrl_firebase_cloud, used for event icons. */
    private static final String EVENT_ICON = "2131166439";

    private static boolean seeded;

    private ComponentEventSeeder() {
    }

    public static synchronized void seedComponentEvents() {
        if (seeded) {
            return;
        }
        seeded = true;
        try {
            Gson gson = new Gson();
            String eventsPath = EventsHandler.CUSTOM_EVENTS_FILE_PATH;
            String listenersPath = EventsHandler.CUSTOM_LISTENERE_FILE_PATH;

            ArrayList<HashMap<String, Object>> events =
                    FileUtil.isExistFile(eventsPath)
                            ? gson.fromJson(FileUtil.readFile(eventsPath), Helper.TYPE_MAP_LIST)
                            : null;
            if (events == null) {
                events = new ArrayList<>();
            }
            ArrayList<HashMap<String, Object>> listeners =
                    FileUtil.isExistFile(listenersPath)
                            ? gson.fromJson(FileUtil.readFile(listenersPath), Helper.TYPE_MAP_LIST)
                            : null;
            if (listeners == null) {
                listeners = new ArrayList<>();
            }

            boolean changed = false;
            for (ConnectorCatalog.Connector connector : ConnectorCatalog.getAll()) {
                String typeName = ConnectorComponents.typeNameOf(connector);
                String shortName = typeName.substring("Cloud".length());
                changed |= addPair(events, listeners, typeName, shortName,
                        connector.name, "success");
                changed |= addPair(events, listeners, typeName, shortName,
                        connector.name, "error");
            }

            if (changed) {
                FileUtil.writeFile(eventsPath, gson.toJson(events));
                FileUtil.writeFile(listenersPath, gson.toJson(listeners));
                EventsHandler.refreshCachedCustomEvents();
                EventsHandler.refreshCachedCustomListeners();
            }
        } catch (Throwable ignored) {
            // Seeding is best-effort; the editor still works without these events.
        }
    }

    private static boolean addPair(@NonNull ArrayList<HashMap<String, Object>> events,
                                   @NonNull ArrayList<HashMap<String, Object>> listeners,
                                   @NonNull String typeName,
                                   @NonNull String shortName,
                                   @NonNull String displayName,
                                   @NonNull String kind) {
        boolean success = kind.equals("success");
        String eventName = "on" + shortName + (success ? "Success" : "Error");
        String listenerName = "Cloud" + shortName + (success ? "SuccessListener" : "ErrorListener");

        boolean changed = false;
        if (findByName(events, eventName) == null) {
            HashMap<String, Object> event = new HashMap<>();
            event.put("name", eventName);
            event.put("var", typeName);
            event.put("listener", listenerName);
            event.put("icon", EVENT_ICON);
            event.put("description", success
                    ? "When a " + displayName + " API call succeeds"
                    : "When a " + displayName + " API call fails");
            if (success) {
                event.put("parameters", "%s.tag %d.status %s.body");
                event.put("code", "@Override\n"
                        + "public void onSuccess(String _param1, double _param2, String _param3) {\n"
                        + "final String _tag = _param1;\n"
                        + "final double _status = _param2;\n"
                        + "final String _body = _param3;\n"
                        + "%s\n"
                        + "}");
                event.put("headerSpec",
                        "when ### api call succeeds tag %s.tag status %d.status body %s.body");
            } else {
                event.put("parameters", "%s.tag %d.status %s.error");
                event.put("code", "@Override\n"
                        + "public void onError(String _param1, double _param2, String _param3) {\n"
                        + "final String _tag = _param1;\n"
                        + "final double _status = _param2;\n"
                        + "final String _error = _param3;\n"
                        + "%s\n"
                        + "}");
                event.put("headerSpec",
                        "when ### api call fails tag %s.tag status %d.status error %s.error");
            }
            events.add(event);
            changed = true;
        }
        if (findByName(listeners, listenerName) == null) {
            HashMap<String, Object> listener = new HashMap<>();
            listener.put("name", listenerName);
            // Literal names keep the wiring greppable and auditable against
            // the generated CloudClient methods (setOnSuccessListener /
            // setOnErrorListener and their listener interfaces).
            if (success) {
                listener.put("code",
                        "###.setOnSuccessListener(new CloudClient.OnSuccessListener() {\n%s\n});");
            } else {
                listener.put("code",
                        "###.setOnErrorListener(new CloudClient.OnErrorListener() {\n%s\n});");
            }
            listener.put("s", "false");
            listener.put("imports", "");
            listeners.add(listener);
            changed = true;
        }
        return changed;
    }

    private static HashMap<String, Object> findByName(@NonNull List<HashMap<String, Object>> list,
                                                      @NonNull String name) {
        for (HashMap<String, Object> entry : list) {
            if (entry != null && name.equals(entry.get("name"))) {
                return entry;
            }
        }
        return null;
    }
}
