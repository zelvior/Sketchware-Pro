// ImportIconActivity.java
package pro.sketchware.activities.importicon;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.util.Pair;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.besome.sketch.lib.base.BaseAppCompatActivity;
import com.besome.sketch.lib.ui.ColorPickerDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import a.a.a.KB;
import a.a.a.MA;
import a.a.a.ResNameValidator;
import a.a.a.UiUtils;
import a.a.a.oB;
import a.a.a.uq;
import a.a.a.wq;
import mod.hey.studios.util.Helper;
import pro.sketchware.R;
import pro.sketchware.activities.importicon.adapters.IconAdapter;
import pro.sketchware.activities.resourceseditor.components.utils.ColorsEditorManager;
import pro.sketchware.databinding.DialogFilterIconsLayoutBinding;
import pro.sketchware.databinding.DialogImportIconsBatchBinding;
import pro.sketchware.databinding.DialogSaveIconBinding;
import pro.sketchware.databinding.ImportIconBinding;
import pro.sketchware.utility.PropertiesUtil;
import pro.sketchware.utility.SvgUtils;

public class ImportIconActivity extends BaseAppCompatActivity implements IconAdapter.OnIconActionListener {

    private static final String ICON_TYPE_OUTLINE = "outline";
    private static final String ICON_TYPE_SHARP = "sharp";
    private static final String ICON_TYPE_TWO_TONE = "twotone";
    private static final String ICON_TYPE_ROUND = "round";
    private static final String ICON_TYPE_BASELINE = "baseline";

    /** Bump this when the bundled icon pack changes, to force re-extraction. */
    private static final String PACK_VERSION = "2";

    private String iconName;
    private ResNameValidator iconNameValidator;
    private MenuItem search;
    private SearchView searchView;
    private final OnBackPressedCallback searchViewCloser = new OnBackPressedCallback(true) {
        @Override
        public void handleOnBackPressed() {
            setEnabled(false);
            if (search.isActionViewExpanded()) {
                search.collapseActionView();
                searchView.setQuery("", true);
            } else {
                getOnBackPressedDispatcher().onBackPressed();
            }
        }
    };

    private ImportIconBinding binding;

    private String sc_id;
    private IconAdapter adapter = null;
    private ArrayList<String> alreadyAddedImageNames;
    private SvgUtils svgUtils;
    private String selected_icon_type = ICON_TYPE_ROUND;
    private int selected_color = Color.parseColor("#9E9E9E");
    private String selected_color_hex = "#9E9E9E";
    private int selectedIconPosition = -1;
    private List<Pair<String, String>> allIconPaths;
    private List<Pair<String, String>> icons;
    private int currentPage = 0;

    private final Map<String, String> iconCategories = new HashMap<>();
    private String categoryFilter = null;

    private boolean isLoading = false;
    private boolean isLastPage = false;

    private ActionMode multiSelectActionMode;

    private int getGridLayoutColumnCount() {
        return (int) (getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density) / 80;
    }

    private boolean doExtractedIconsExist() {
        return new oB().e(wq.getExtractedIconPackStoreLocation());
    }

    /**
     * @return Whether the extracted icon pack matches the bundled pack version,
     * so outdated (or missing) extractions are replaced on start-up.
     */
    private boolean isIconPackUpToDate() {
        File versionFile = new File(wq.getExtractedIconPackStoreLocation(), "pack_version.txt");
        if (!versionFile.isFile()) return false;
        try {
            String content = new String(Files.readAllBytes(versionFile.toPath()), StandardCharsets.UTF_8).trim();
            return PACK_VERSION.equals(content);
        } catch (IOException e) {
            return false;
        }
    }

    private void extractIcons() {
        KB.a(this, "icons" + File.separator + "icon_pack.zip", wq.getExtractedIconPackStoreLocation());
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (binding.imageList.getLayoutManager() instanceof GridLayoutManager manager) {
            manager.setSpanCount(getGridLayoutColumnCount());
        }
        binding.imageList.requestLayout();
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ImportIconBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ColorPickerDialog colorpicker = new ColorPickerDialog(this, 0xFF9E9E9E, false, false);
        svgUtils = new SvgUtils(this);
        Toolbar toolbar = binding.toolbar.toolbar;
        binding.toolbar.layoutMainLogo.setVisibility(View.GONE);
        setSupportActionBar(toolbar);
        Objects.requireNonNull(getSupportActionBar()).setTitle(R.string.design_manager_icon_actionbar_title);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setDisplayShowTitleEnabled(true);
        toolbar.setNavigationOnClickListener(v -> {
            if (!UiUtils.a()) {
                onBackPressed();
            }
        });

        sc_id = getIntent().getStringExtra("sc_id");
        alreadyAddedImageNames = getIntent().getStringArrayListExtra("imageNames");

        binding.imageList.setLayoutManager(new SafeGridLayoutManager(getBaseContext(), getGridLayoutColumnCount()));
        binding.imageList.setHasFixedSize(true);
        binding.imageList.setItemViewCacheSize(20);
        binding.imageList.getRecycledViewPool().setMaxRecycledViews(0, 30);
        adapter = new IconAdapter(this, selected_icon_type, selected_color, this);
        binding.imageList.setAdapter(adapter);
        k();

        binding.filterIconsButton.setOnClickListener(v -> showFilterDialog());

        loadIconCategories();
        binding.categoryChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int chipId = checkedIds.get(0);
            categoryFilter = chipId == R.id.chip_all ? null
                    : chipId == R.id.chip_basic ? "basic"
                    : chipId == R.id.chip_navigation ? "navigation"
                    : chipId == R.id.chip_media ? "media"
                    : chipId == R.id.chip_status ? "status"
                    : chipId == R.id.chip_communication ? "communication"
                    : chipId == R.id.chip_file ? "file"
                    : null;
            listIcons();
        });
        binding.categoryChips.check(R.id.chip_all);

        binding.imageList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);

                if (isLoading || isLastPage) return;

                GridLayoutManager layoutManager = (GridLayoutManager) recyclerView.getLayoutManager();
                if (layoutManager != null) {
                    int visibleItemCount = layoutManager.getChildCount();
                    int totalItemCount = layoutManager.getItemCount();
                    int firstVisibleItemPosition = layoutManager.findFirstVisibleItemPosition();

                    if ((visibleItemCount + firstVisibleItemPosition) >= totalItemCount
                            && firstVisibleItemPosition >= 0) {
                        // Reached the end, load more items
                        isLoading = true;
                        loadMoreItems();
                    }
                }
            }
        });


        new Handler().postDelayed(() -> new InitialIconLoader(this).execute(), 300L);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_import_icon, menu);
        search = menu.findItem(R.id.menu_find);
        searchView = (SearchView) search.getActionView();
        searchView.setQueryHint(getString(R.string.search));
        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                return false;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                filterIcons(newText);
                return true;
            }
        });
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.menu_find) {
            searchViewCloser.setEnabled(true);
            getOnBackPressedDispatcher().addCallback(this, searchViewCloser);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void setIconName(int iconPosition) {
        iconName = ("icon_" + adapter.getCurrentList().get(iconPosition).first + "_" + selected_icon_type);
    }

    private void setIconColor() {
        new IconColorChangedIconLoader(this).execute();
    }

    private void loadIconCategories() {
        File manifest = new File(wq.getExtractedIconPackStoreLocation(), "categories.json");
        if (!manifest.isFile()) return;
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new FileReader(manifest))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
        } catch (IOException e) {
            return;
        }
        try {
            JsonElement root = JsonParser.parseString(sb.toString());
            JsonElement icons = root.getAsJsonObject().get("icons");
            if (icons == null || !icons.isJsonObject()) return;
            for (Map.Entry<String, JsonElement> entry : icons.getAsJsonObject().entrySet()) {
                iconCategories.put(entry.getKey(), entry.getValue().getAsString());
            }
        } catch (Exception ignored) {
            // No category metadata: filtering stays disabled, chips are inert.
        }
    }

    private void listIcons() {
        allIconPaths = new ArrayList<>();

        String iconPackStoreLocation = wq.getExtractedIconPackStoreLocation() + File.separator + "svg/";
        try (Stream<Path> iconFiles = Files.list(Paths.get(iconPackStoreLocation))) {
            iconFiles.map(Path::getFileName)
                    .map(Path::toString)
                    .forEach(folderName -> {
                        if (categoryFilter != null
                                && !categoryFilter.equals(iconCategories.get(folderName))) return;
                        allIconPaths.add(new Pair<>(
                                folderName,
                                Paths.get(iconPackStoreLocation, folderName).toString()
                        ));
                    });
        } catch (IOException e) {
            e.printStackTrace();
        }

        icons = new ArrayList<>();
        currentPage = 0; // Reset currentPage to zero
        isLastPage = false;
        Log.d("icons", "Found " + allIconPaths.size() + " icons");
        runOnUiThread(this::loadMoreItems);
    }

    private void loadMoreItems() {
        if (allIconPaths == null || allIconPaths.isEmpty()) {
            isLoading = false;
            return;
        }

        int ITEMS_PER_PAGE = 40;
        int start = currentPage * ITEMS_PER_PAGE;
        int end = Math.min(start + ITEMS_PER_PAGE, allIconPaths.size());

        if (start < end) {
            List<Pair<String, String>> newItems = allIconPaths.subList(start, end);
            icons.addAll(newItems);
            adapter.submitList(new ArrayList<>(icons));
            currentPage++;
        } else {
            // No more items to load
            isLastPage = true;
        }
        isLoading = false;
    }


    private void filterIcons(String query) {
        if (allIconPaths == null) {
            return;
        }

        if (query == null || query.trim().isEmpty()) {
            icons.clear();
            currentPage = 0;
            isLastPage = false;
            loadMoreItems();
            return;
        }

        var filteredIcons = new ArrayList<Pair<String, String>>();
        String lowerQuery = query.trim().toLowerCase();
        for (Pair<String, String> icon : allIconPaths) {
            if (icon.first != null && icon.first.toLowerCase().contains(lowerQuery)) {
                filteredIcons.add(icon);
            }
        }
        isLastPage = true;
        icons.clear();
        icons.addAll(filteredIcons);
        adapter.submitList(new ArrayList<>(icons));
    }

    private void showFilterDialog() {
        DialogFilterIconsLayoutBinding dialogBinding = DialogFilterIconsLayoutBinding.inflate(getLayoutInflater());

        var dialog = new MaterialAlertDialogBuilder(this)
                .setView(dialogBinding.getRoot())
                .setTitle(R.string.common_word_filter_icons)
                .setNegativeButton(R.string.common_word_cancel, (dialogInterface, i) -> dialogInterface.dismiss())
                .setPositiveButton(R.string.import_icon_apply, null)
                .create();
        dialog.setView(dialogBinding.getRoot());

        dialogBinding.selectColour.setText(selected_color_hex);
        dialogBinding.selectColour.setBackgroundColor(selected_color);

        if (Color.red(selected_color) * 0.299 + Color.green(selected_color) * 0.587 + Color.blue(selected_color) * 0.114 > 186) {
            dialogBinding.selectColour.setTextColor(Color.BLACK);
        } else {
            dialogBinding.selectColour.setTextColor(Color.WHITE);
        }
        dialogBinding.selectColour.setOnClickListener(view -> {
            ColorPickerDialog colorPicker = new ColorPickerDialog(this, selected_color_hex, false, false, sc_id);
            colorPicker.a(new ColorPickerDialog.b() {
                @Override
                public void a(int var1) {
                    selected_color = var1;
                    selected_color_hex = "#" + String.format("%06X", var1 & (0x00FFFFFF));
                    dialogBinding.selectColour.setText(selected_color_hex);
                    adapter.setSelectedColor(selected_color);
                    adapter.notifyDataSetChanged();

                    dialogBinding.selectColour.setBackgroundColor(selected_color);

                    if (Color.red(selected_color) * 0.299 + Color.green(selected_color) * 0.587 + Color.blue(selected_color) * 0.114 > 186) {
                        dialogBinding.selectColour.setTextColor(Color.BLACK);
                    } else {
                        dialogBinding.selectColour.setTextColor(Color.WHITE);
                    }
                }

                @Override
                public void a(String var1, int var2) {
                    selected_color = var2;
                    selected_color_hex = "@color/" + var1;
                    dialogBinding.selectColour.setText(selected_color_hex);
                    adapter.setSelectedColor(selected_color);
                    adapter.notifyDataSetChanged();

                    dialogBinding.selectColour.setBackgroundColor(selected_color);

                    if (Color.red(selected_color) * 0.299 + Color.green(selected_color) * 0.587 + Color.blue(selected_color) * 0.114 > 186) {
                        dialogBinding.selectColour.setTextColor(Color.BLACK);
                    } else {
                        dialogBinding.selectColour.setTextColor(Color.WHITE);
                    }
                }
            });
            colorPicker.materialColorAttr((attr, attrColor) -> {
                attr = "?attr/" + attr;
                selected_color = PropertiesUtil.parseColor(new ColorsEditorManager(sc_id).getColorValue(getApplicationContext(), attr, 3));
                selected_color_hex = attr;
                dialogBinding.selectColour.setText(selected_color_hex);
                adapter.setSelectedColor(selected_color);
                adapter.notifyDataSetChanged();

                dialogBinding.selectColour.setBackgroundColor(selected_color);

                if (Color.red(selected_color) * 0.299 + Color.green(selected_color) * 0.587 + Color.blue(selected_color) * 0.114 > 186) {
                    dialogBinding.selectColour.setTextColor(Color.BLACK);
                } else {
                    dialogBinding.selectColour.setTextColor(Color.WHITE);
                }
            });
            colorPicker.showAtLocation(view, Gravity.CENTER, 0, 0);
        });

        switch (selected_icon_type) {
            case ICON_TYPE_OUTLINE -> dialogBinding.chipGroupStyle.check(R.id.chip_outline);
            case ICON_TYPE_BASELINE -> dialogBinding.chipGroupStyle.check(R.id.chip_baseline);
            case ICON_TYPE_SHARP -> dialogBinding.chipGroupStyle.check(R.id.chip_sharp);
            case ICON_TYPE_TWO_TONE -> dialogBinding.chipGroupStyle.check(R.id.chip_twotone);
            case ICON_TYPE_ROUND -> dialogBinding.chipGroupStyle.check(R.id.chip_round);
        }

        dialog.setOnShowListener(dialogInterface -> {

            Button positiveButton = ((AlertDialog) dialogInterface).getButton(DialogInterface.BUTTON_POSITIVE);
            positiveButton.setOnClickListener(view -> {
                int checkedChipId = dialogBinding.chipGroupStyle.getCheckedChipId();
                if (checkedChipId == R.id.chip_outline && !selected_icon_type.equals(ICON_TYPE_OUTLINE)) {
                    updateIcons(ICON_TYPE_OUTLINE);
                }
                if (checkedChipId == R.id.chip_twotone && !selected_icon_type.equals(ICON_TYPE_TWO_TONE)) {
                    updateIcons(ICON_TYPE_TWO_TONE);
                }
                if (checkedChipId == R.id.chip_baseline && !selected_icon_type.equals(ICON_TYPE_BASELINE)) {
                    updateIcons(ICON_TYPE_BASELINE);
                }
                if (checkedChipId == R.id.chip_sharp && !selected_icon_type.equals(ICON_TYPE_SHARP)) {
                    updateIcons(ICON_TYPE_SHARP);
                }
                if (checkedChipId == R.id.chip_round && !selected_icon_type.equals(ICON_TYPE_ROUND)) {
                    updateIcons(ICON_TYPE_ROUND);
                }
                dialogInterface.dismiss();

            });
        });

        dialog.show();

    }

    private void updateIcons(String type) {
        selected_icon_type = type;
        adapter.setSelectedIconType(selected_icon_type);
        adapter.notifyDataSetChanged();
    }

    private void showSaveDialog(int iconPosition) {
        DialogSaveIconBinding dialogBinding = DialogSaveIconBinding.inflate(getLayoutInflater());

        var dialog = new MaterialAlertDialogBuilder(this)
                .setView(dialogBinding.getRoot())
                .setTitle(R.string.common_word_save)
                .setNegativeButton(R.string.common_word_cancel, (dialogInterface, i) -> dialogInterface.dismiss())
                .setPositiveButton(R.string.common_word_save, null)
                .create();

        dialog.setOnShowListener(dialogInterface -> {
            Button positiveButton = ((AlertDialog) dialogInterface).getButton(DialogInterface.BUTTON_POSITIVE);
            positiveButton.setOnClickListener(view -> {
                if (iconNameValidator.b() && selectedIconPosition >= 0 && adapter != null && selectedIconPosition < adapter.getCurrentList().size()) {
                    String resFullname = adapter.getCurrentList().get(selectedIconPosition).second + File.separator + selected_icon_type + ".svg";
                    Intent intent = new Intent();
                    intent.putExtra("iconName", Helper.getText(dialogBinding.inputText));
                    intent.putExtra("iconPath", resFullname);

                    intent.putExtra("iconColor", selected_color);
                    intent.putExtra("iconColorHex", selected_color_hex);
                    setResult(Activity.RESULT_OK, intent);
                    finish();
                } else {
                    return;
                }
                dialogInterface.dismiss();
            });
        });

        if (adapter == null || iconPosition < 0 || iconPosition >= adapter.getCurrentList().size()) {
            return;
        }

        svgUtils.loadImage(dialogBinding.icon, adapter.getCurrentList().get(iconPosition).second + File.separator + selected_icon_type + ".svg");
        dialogBinding.icon.setColorFilter(selected_color, PorterDuff.Mode.SRC_IN);
        iconNameValidator = new ResNameValidator(getApplicationContext(), dialogBinding.textInputLayout, uq.b, alreadyAddedImageNames);
        dialogBinding.licenceInfo.setOnClickListener(v -> {
            Uri webpage = Uri.parse("https://www.apache.org/licenses/LICENSE-2.0.txt");
            Intent intent = new Intent(Intent.ACTION_VIEW, webpage);
            if (intent.resolveActivity(getPackageManager()) != null) {
                startActivity(intent);
            }
        });
        dialogBinding.inputText.setText(iconName);
        dialog.setView(dialogBinding.getRoot());
        dialog.show();
    }

    // ------------------------------------------------------------------
    // Multi-select batch import
    // ------------------------------------------------------------------

    @Override
    public void onIconSelected(int position) {
        if (UiUtils.a()) return;
        if (adapter == null || position < 0 || position >= adapter.getCurrentList().size()) {
            return;
        }
        if (adapter.isSelectionMode()) {
            adapter.toggleSelection(adapter.getCurrentList().get(position).first);
            adapter.notifyItemChanged(position);
            if (adapter.getSelectedNames().isEmpty()) {
                exitMultiSelectMode();
            } else if (multiSelectActionMode != null) {
                multiSelectActionMode.setTitle(getString(R.string.import_icon_multi_selected_count, adapter.getSelectedNames().size()));
                multiSelectActionMode.invalidate();
            }
            return;
        }
        selectedIconPosition = position;
        setIconName(position);
        showSaveDialog(position);
    }

    @Override
    public void onIconLongPressed(int position) {
        if (UiUtils.a()) return;
        if (adapter == null || position < 0 || position >= adapter.getCurrentList().size()) {
            return;
        }
        if (!adapter.isSelectionMode()) {
            adapter.setSelectionMode(true);
            multiSelectActionMode = startActionMode(new MultiSelectActionMode());
        }
        String name = adapter.getCurrentList().get(position).first;
        if (!adapter.isNameSelected(name)) {
            adapter.selectName(name);
            adapter.notifyItemChanged(position);
        }
        if (multiSelectActionMode != null) {
            multiSelectActionMode.setTitle(getString(R.string.import_icon_multi_selected_count, adapter.getSelectedNames().size()));
            multiSelectActionMode.invalidate();
        }
    }

    private void exitMultiSelectMode() {
        if (multiSelectActionMode != null) {
            multiSelectActionMode.finish();
        } else if (adapter != null && adapter.isSelectionMode()) {
            adapter.setSelectionMode(false);
        }
    }

    private class MultiSelectActionMode implements ActionMode.Callback {
        @Override
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            getMenuInflater().inflate(R.menu.menu_import_icon_multi, menu);
            mode.setTitle(getString(R.string.import_icon_multi_selected_count, adapter.getSelectedNames().size()));
            return true;
        }

        @Override
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            return false;
        }

        @Override
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            int id = item.getItemId();
            if (id == R.id.menu_select_all) {
                adapter.selectAllVisible();
                mode.setTitle(getString(R.string.import_icon_multi_selected_count, adapter.getSelectedNames().size()));
                return true;
            } else if (id == R.id.menu_import_selected) {
                if (!adapter.getSelectedNames().isEmpty()) {
                    showBatchSaveDialog(new ArrayList<>(adapter.getSelectedNames()));
                }
                return true;
            }
            return false;
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            multiSelectActionMode = null;
            if (adapter != null && adapter.isSelectionMode()) {
                adapter.setSelectionMode(false);
            }
        }
    }

    /**
     * Offers a naming strategy for the selected icons and returns the batch to
     * the caller as {@code iconNames} / {@code iconPaths} extras.
     */
    private void showBatchSaveDialog(ArrayList<String> selectedNames) {
        if (selectedNames.isEmpty()) return;

        DialogImportIconsBatchBinding dialogBinding = DialogImportIconsBatchBinding.inflate(getLayoutInflater());
        dialogBinding.batchSummary.setText(getString(R.string.import_icon_batch_title, selectedNames.size()));

        GradientDrawable swatch = new GradientDrawable();
        swatch.setShape(GradientDrawable.OVAL);
        swatch.setColor(selected_color);
        dialogBinding.colorSwatch.setBackground(swatch);
        dialogBinding.colorLabel.setText(getString(R.string.import_icon_batch_color_label, selected_color_hex));

        dialogBinding.namingChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            boolean baseNaming = checkedIds.get(0) == R.id.chip_naming_base;
            dialogBinding.tiBaseName.setVisibility(baseNaming ? View.VISIBLE : View.GONE);
        });

        var dialog = new MaterialAlertDialogBuilder(this)
                .setView(dialogBinding.getRoot())
                .setTitle(R.string.import_icon_multi_import)
                .setNegativeButton(R.string.common_word_cancel, (dialogInterface, i) -> dialogInterface.dismiss())
                .setPositiveButton(R.string.common_word_save, null)
                .create();

        dialog.setOnShowListener(dialogInterface -> {
            Button positiveButton = ((AlertDialog) dialogInterface).getButton(DialogInterface.BUTTON_POSITIVE);
            positiveButton.setOnClickListener(view -> {
                boolean baseNaming = dialogBinding.namingChips.getCheckedChipId() == R.id.chip_naming_base;
                String baseName = Helper.getText(dialogBinding.inputBaseName);
                if (baseNaming && (baseName == null || baseName.trim().isEmpty())) {
                    dialogBinding.tiBaseName.setError(Helper.getResString(R.string.import_icon_batch_error_base_name));
                    return;
                }

                Set<String> usedNames = new LinkedHashSet<>();
                if (alreadyAddedImageNames != null) {
                    for (String name : alreadyAddedImageNames) {
                        if (name != null) usedNames.add(name);
                    }
                }

                ArrayList<String> resultNames = new ArrayList<>();
                ArrayList<String> resultPaths = new ArrayList<>();
                int index = 1;
                for (String iconNameKey : selectedNames) {
                    Pair<String, String> iconPair = findIconByName(iconNameKey);
                    if (iconPair == null) continue;
                    String rawName = baseNaming
                            ? baseName.trim() + (index == 1 ? "" : "_" + index)
                            : "icon_" + iconNameKey + "_" + selected_icon_type;
                    String finalName = makeUniqueName(sanitizeResourceName(rawName), usedNames);
                    usedNames.add(finalName);
                    resultNames.add(finalName);
                    resultPaths.add(iconPair.second + File.separator + selected_icon_type + ".svg");
                    index++;
                }

                if (resultNames.isEmpty()) {
                    dialogInterface.dismiss();
                    return;
                }

                Intent intent = new Intent();
                intent.putStringArrayListExtra("iconNames", resultNames);
                intent.putStringArrayListExtra("iconPaths", resultPaths);
                intent.putExtra("iconColor", selected_color);
                intent.putExtra("iconColorHex", selected_color_hex);
                setResult(Activity.RESULT_OK, intent);
                dialogInterface.dismiss();
                finish();
            });
        });

        dialog.show();
    }

    private Pair<String, String> findIconByName(String name) {
        if (adapter == null) return null;
        for (Pair<String, String> pair : adapter.getCurrentList()) {
            if (name.equals(pair.first)) return pair;
        }
        return null;
    }

    /**
     * Normalizes an arbitrary string into a valid Android resource name
     * ({@code [a-z][a-z0-9_]*}).
     */
    private String sanitizeResourceName(String raw) {
        String name = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        name = name.replaceAll("_+", "_");
        if (name.isEmpty()) {
            name = "icon";
        }
        if (!Character.isLetter(name.charAt(0))) {
            name = "icon_" + name;
        }
        if (name.length() > 50) {
            name = name.substring(0, 50);
        }
        return name;
    }

    private String makeUniqueName(String base, Set<String> usedNames) {
        String candidate = base;
        int suffix = 2;
        while (usedNames.contains(candidate)) {
            candidate = base + "_" + suffix;
            suffix++;
        }
        return candidate;
    }

    @Override
    public void onDestroy() {
        if (multiSelectActionMode != null) {
            multiSelectActionMode.finish();
            multiSelectActionMode = null;
        }
        super.onDestroy();
    }

    private static class InitialIconLoader extends MA {
        private final WeakReference<ImportIconActivity> activity;

        public InitialIconLoader(ImportIconActivity activity) {
            super(activity);
            this.activity = new WeakReference<>(activity);
            activity.addTask(this);
        }

        @Override
        public void a() {
            var activity = this.activity.get();
            activity.h();
            activity.setIconColor();
        }

        @Override
        public void b() {
            var activity = this.activity.get();
            if (!activity.doExtractedIconsExist() || !activity.isIconPackUpToDate()) {
                new oB().b(wq.getExtractedIconPackStoreLocation());
                activity.extractIcons();
            }
        }

        @Override
        public void a(String str) {
            activity.get().h();
        }

    }

    private static class IconColorChangedIconLoader extends MA {
        private final WeakReference<ImportIconActivity> activity;

        public IconColorChangedIconLoader(ImportIconActivity activity) {
            super(activity);
            this.activity = new WeakReference<>(activity);
            activity.addTask(this);
            activity.k();
        }

        @Override
        public void a() {
            var activity = this.activity.get();
            activity.h();
            activity.selectedIconPosition = -1;
        }

        @Override
        public void b() {
            var activity = this.activity.get();
            activity.listIcons();
            activity.runOnUiThread(() -> {
                if (activity.searchView != null) {
                    activity.searchView.setQuery("", false);
                }
            });
        }

        @Override
        public void a(String str) {
            activity.get().h();
        }
    }

    private static class SafeGridLayoutManager extends GridLayoutManager {
        public SafeGridLayoutManager(Context context, int spanCount) {
            super(context, spanCount);
        }

        @Override
        public void onLayoutChildren(RecyclerView.Recycler recycler, RecyclerView.State state) {
            try {
                super.onLayoutChildren(recycler, state);
            } catch (IndexOutOfBoundsException e) {
                Log.e("ImportIconActivity", "Inconsistency detected in SafeGridLayoutManager", e);
            }
        }
    }
}
