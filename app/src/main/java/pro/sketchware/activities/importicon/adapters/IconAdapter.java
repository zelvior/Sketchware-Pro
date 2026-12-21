package pro.sketchware.activities.importicon.adapters;


import android.content.Context;
import android.graphics.PorterDuff;
import android.util.Pair;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import pro.sketchware.databinding.ImportIconListItemBinding;
import pro.sketchware.utility.SvgUtils;

public class IconAdapter extends RecyclerView.Adapter<IconAdapter.ViewHolder> {

    private final List<Pair<String, String>> items = new ArrayList<>();
    private final Set<String> selectedNames = new LinkedHashSet<>();
    private final SvgUtils svgUtils;
    private final OnIconActionListener listener;
    private String selected_icon_type;
    private int selected_color;
    private boolean selectionMode = false;

    public IconAdapter(Context context, String selected_icon_type, int selected_color, OnIconActionListener listener) {
        svgUtils = new SvgUtils(context);
        this.selected_icon_type = selected_icon_type;
        this.selected_color = selected_color;
        this.listener = listener;
    }

    public void submitList(List<Pair<String, String>> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    public List<Pair<String, String>> getCurrentList() {
        return items;
    }

    public void setSelectedIconType(String selected_icon_type) {
        this.selected_icon_type = selected_icon_type;
    }

    public void setSelectedColor(int selected_color) {
        this.selected_color = selected_color;
    }

    public boolean isSelectionMode() {
        return selectionMode;
    }

    public void setSelectionMode(boolean selectionMode) {
        this.selectionMode = selectionMode;
        if (!selectionMode) {
            selectedNames.clear();
        }
        notifyDataSetChanged();
    }

    public void toggleSelection(String iconName) {
        if (!selectedNames.remove(iconName)) {
            selectedNames.add(iconName);
        }
    }

    public void selectName(String iconName) {
        selectedNames.add(iconName);
    }

    public void clearSelection() {
        selectedNames.clear();
        notifyDataSetChanged();
    }

    public void selectAllVisible() {
        for (Pair<String, String> item : items) {
            selectedNames.add(item.first);
        }
        notifyDataSetChanged();
    }

    public boolean isNameSelected(String iconName) {
        return selectedNames.contains(iconName);
    }

    public Set<String> getSelectedNames() {
        return selectedNames;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Pair<String, String> item = items.get(position);
        String filePath = item.second + File.separator + selected_icon_type + ".svg";
        svgUtils.loadImage(holder.itemBinding.img, filePath);
        holder.itemBinding.img.setColorFilter(selected_color, PorterDuff.Mode.SRC_IN);
        holder.itemBinding.title.setText(item.first);
        boolean checked = selectionMode && selectedNames.contains(item.first);
        holder.itemBinding.checkIndicator.setVisibility(checked ? View.VISIBLE : View.GONE);
    }

    @Override
    @NonNull
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ImportIconListItemBinding binding = ImportIconListItemBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    public interface OnIconActionListener {
        void onIconSelected(int position);

        void onIconLongPressed(int position);
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        private final ImportIconListItemBinding itemBinding;

        public ViewHolder(ImportIconListItemBinding binding) {
            super(binding.getRoot());
            itemBinding = binding;
            binding.getRoot().setOnClickListener(v -> {
                int position = getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION && position < items.size() && listener != null) {
                    listener.onIconSelected(position);
                }
            });
            binding.getRoot().setOnLongClickListener(v -> {
                int position = getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION && position < items.size() && listener != null) {
                    listener.onIconLongPressed(position);
                    return true;
                }
                return false;
            });
        }
    }
}
