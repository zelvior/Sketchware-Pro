package pro.sketchware.connectors;

import android.annotation.SuppressLint;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import pro.sketchware.databinding.ItemConnectorHeaderBinding;
import pro.sketchware.databinding.ItemPublicApiBinding;

/**
 * Searchable list adapter for the public API catalog. Shows enabled APIs when
 * the query is empty and matching entries (capped) while searching.
 */
public class PublicApisAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_API = 1;
    private static final int MAX_RESULTS = 200;

    private final PublicApiManager manager;
    private final OnApiActionListener listener;
    private final List<Object> items = new ArrayList<>();
    private String query = "";

    public interface OnApiActionListener {
        void onApiClicked(PublicApiCatalog.PublicApi api);

        void onEnableToggled(PublicApiCatalog.PublicApi api, boolean enabled);
    }

    public PublicApisAdapter(PublicApiManager manager, OnApiActionListener listener) {
        this.manager = manager;
        this.listener = listener;
        refresh();
    }

    public TextWatcher newSearchWatcher() {
        return new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                refresh();
            }
        };
    }

    /** Rebuilds visible rows for the current query. */
    public void refresh() {
        items.clear();
        if (query.isEmpty()) {
            List<String> enabledIds = manager.getEnabledIds();
            if (!enabledIds.isEmpty()) {
                items.add("Enabled in this project");
                for (String id : enabledIds) {
                    PublicApiCatalog.PublicApi api = PublicApiCatalog.byId(id);
                    if (api != null) items.add(api);
                }
            }
            // Show the whole catalog grouped by category so the screen is
            // never empty; sections make the long list navigable.
            for (var group : PublicApiCatalog.groupedByCategory().entrySet()) {
                items.add(group.getKey());
                items.addAll(group.getValue());
            }
        } else {
            List<PublicApiCatalog.PublicApi> matches = new ArrayList<>();
            for (PublicApiCatalog.PublicApi api : PublicApiCatalog.getAll()) {
                if (matches.size() >= MAX_RESULTS) break;
                if (api.name.toLowerCase(Locale.ROOT).contains(query)
                        || (api.description != null && api.description.toLowerCase(Locale.ROOT).contains(query))
                        || (api.category != null && api.category.toLowerCase(Locale.ROOT).contains(query))) {
                    matches.add(api);
                }
            }
            if (!matches.isEmpty()) {
                items.add("Search results");
                items.addAll(matches);
            }
        }
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position) instanceof String ? VIEW_TYPE_HEADER : VIEW_TYPE_API;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_HEADER) {
            return new HeaderHolder(ItemConnectorHeaderBinding.inflate(inflater, parent, false));
        }
        return new ApiHolder(ItemPublicApiBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (holder instanceof HeaderHolder headerHolder) {
            headerHolder.binding.headerTitle.setText((String) items.get(position));
        } else if (holder instanceof ApiHolder apiHolder) {
            apiHolder.bind((PublicApiCatalog.PublicApi) items.get(position));
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class HeaderHolder extends RecyclerView.ViewHolder {
        final ItemConnectorHeaderBinding binding;

        HeaderHolder(ItemConnectorHeaderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    class ApiHolder extends RecyclerView.ViewHolder {
        final ItemPublicApiBinding binding;

        ApiHolder(ItemPublicApiBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        @SuppressLint("SetTextI18n")
        void bind(PublicApiCatalog.PublicApi api) {
            binding.apiName.setText(api.name);
            binding.apiDescription.setText(api.description);
            binding.apiMeta.setText((api.https ? "HTTPS" : "HTTP")
                    + " · auth: " + (api.auth == null || api.auth.isEmpty() ? "No" : api.auth)
                    + " · CORS: " + (api.cors == null || api.cors.isEmpty() ? "?" : api.cors));

            boolean enabled = manager.isEnabled(api.id);
            binding.apiSwitch.setOnCheckedChangeListener(null);
            binding.apiSwitch.setChecked(enabled);
            binding.apiSwitch.setOnCheckedChangeListener((button, isChecked) -> {
                if (listener != null) {
                    listener.onEnableToggled(api, isChecked);
                }
            });
            binding.getRoot().setOnClickListener(v -> {
                if (listener != null) {
                    listener.onApiClicked(api);
                }
            });
        }
    }
}
