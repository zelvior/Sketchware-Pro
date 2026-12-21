package pro.sketchware.connectors;

import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import pro.sketchware.R;
import pro.sketchware.databinding.ItemConnectorBinding;
import pro.sketchware.databinding.ItemConnectorHeaderBinding;

/**
 * List adapter for {@link ConnectorsActivity}: category headers plus one row
 * per connector, each with an enable switch and a status label.
 */
public class ConnectorsAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_CONNECTOR = 1;

    private final List<Object> items = new ArrayList<>();
    private final ConnectorManager manager;
    private final OnConnectorActionListener listener;

    public interface OnConnectorActionListener {
        void onConnectorClicked(ConnectorCatalog.Connector connector);

        void onEnableToggled(ConnectorCatalog.Connector connector, boolean enabled);
    }

    public ConnectorsAdapter(ConnectorManager manager, OnConnectorActionListener listener) {
        this.manager = manager;
        this.listener = listener;
        rebuild();
    }

    /** Rebuilds the flat item list from the catalog grouped by category. */
    public void rebuild() {
        items.clear();
        for (var entry : ConnectorCatalog.groupedByCategory().entrySet()) {
            items.add(categoryTitle(entry.getKey()));
            items.addAll(entry.getValue());
        }
        notifyDataSetChanged();
    }

    private String categoryTitle(String category) {
        return switch (category) {
            case ConnectorCatalog.CATEGORY_DATABASE ->
                    mod.hey.studios.util.Helper.getResString(R.string.connectors_category_database);
            case ConnectorCatalog.CATEGORY_STORAGE ->
                    mod.hey.studios.util.Helper.getResString(R.string.connectors_category_storage);
            case ConnectorCatalog.CATEGORY_MESSAGING ->
                    mod.hey.studios.util.Helper.getResString(R.string.connectors_category_messaging);
            case ConnectorCatalog.CATEGORY_EMAIL ->
                    mod.hey.studios.util.Helper.getResString(R.string.connectors_category_email);
            case ConnectorCatalog.CATEGORY_PAYMENTS ->
                    mod.hey.studios.util.Helper.getResString(R.string.connectors_category_payments);
            case ConnectorCatalog.CATEGORY_AI ->
                    mod.hey.studios.util.Helper.getResString(R.string.connectors_category_ai);
            case ConnectorCatalog.CATEGORY_AUTOMATION ->
                    mod.hey.studios.util.Helper.getResString(R.string.connectors_category_automation);
            case ConnectorCatalog.CATEGORY_DEVELOPER ->
                    mod.hey.studios.util.Helper.getResString(R.string.connectors_category_developer);
            default -> category;
        };
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position) instanceof String ? VIEW_TYPE_HEADER : VIEW_TYPE_CONNECTOR;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_HEADER) {
            return new HeaderHolder(ItemConnectorHeaderBinding.inflate(inflater, parent, false));
        }
        return new ConnectorHolder(ItemConnectorBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (holder instanceof HeaderHolder headerHolder) {
            headerHolder.binding.headerTitle.setText((String) items.get(position));
        } else if (holder instanceof ConnectorHolder connectorHolder) {
            connectorHolder.bind((ConnectorCatalog.Connector) items.get(position));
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

    class ConnectorHolder extends RecyclerView.ViewHolder {
        final ItemConnectorBinding binding;

        ConnectorHolder(ItemConnectorBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        @SuppressLint("SetTextI18n")
        void bind(ConnectorCatalog.Connector connector) {
            binding.connectorIcon.setImageResource(ConnectorComponents.iconById(
                    ConnectorComponents.componentIdOf(connector)));
            binding.connectorTitle.setText(connector.name);
            binding.connectorDescription.setText(connector.description);

            boolean enabled = manager.isEnabled(connector.id);
            binding.connectorStatus.setText(enabled
                    ? binding.getRoot().getContext().getString(R.string.connectors_status_on)
                    : binding.getRoot().getContext().getString(R.string.connectors_status_off));
            binding.connectorStatus.setSelected(enabled);

            binding.connectorSwitch.setOnCheckedChangeListener(null);
            binding.connectorSwitch.setChecked(enabled);
            binding.connectorSwitch.setOnCheckedChangeListener((button, isChecked) -> {
                binding.connectorStatus.setText(isChecked
                        ? binding.getRoot().getContext().getString(R.string.connectors_status_on)
                        : binding.getRoot().getContext().getString(R.string.connectors_status_off));
                binding.connectorStatus.setSelected(isChecked);
                if (listener != null) {
                    listener.onEnableToggled(connector, isChecked);
                }
            });

            binding.getRoot().setOnClickListener(v -> {
                if (listener != null) {
                    listener.onConnectorClicked(connector);
                }
            });
        }
    }
}
