package pro.sketchware.connectors;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.besome.sketch.lib.base.BaseAppCompatActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.Objects;

import pro.sketchware.R;
import pro.sketchware.databinding.ActivityPublicApisBinding;

/**
 * In-app browser for the public-apis.org catalog with per-project
 * enable/disable and optional auth tokens (sealed at rest).
 */
public class PublicApisActivity extends BaseAppCompatActivity
        implements PublicApisAdapter.OnApiActionListener {

    public static final String EXTRA_SC_ID = "sc_id";

    private ActivityPublicApisBinding binding;
    private PublicApiManager manager;
    private PublicApisAdapter adapter;
    private String sc_id;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityPublicApisBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        sc_id = getIntent().getStringExtra(EXTRA_SC_ID);
        if (sc_id == null) {
            finish();
            return;
        }
        manager = PublicApiManager.load(sc_id);

        var toolbar = binding.toolbar.toolbar;
        binding.toolbar.layoutMainLogo.setVisibility(View.GONE);
        setSupportActionBar(toolbar);
        Objects.requireNonNull(getSupportActionBar()).setTitle(R.string.public_apis_title);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        adapter = new PublicApisAdapter(manager, this);
        binding.apisList.setLayoutManager(new LinearLayoutManager(this));
        binding.apisList.setAdapter(adapter);
        binding.searchInput.addTextChangedListener(adapter.newSearchWatcher());

        // The catalog is ~900 KB of JSON: parse it off the main thread so the
        // screen appears instantly even on low-end devices.
        binding.emptyHint.setText(R.string.public_apis_loading);
        new Thread(() -> {
            PublicApiCatalog.getAll();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                adapter.refresh();
                updateEmptyHint();
            });
        }, "PublicApis-load").start();
    }

    private void updateEmptyHint() {
        boolean empty = adapter.getItemCount() == 0;
        if (empty) {
            binding.emptyHint.setText(R.string.public_apis_empty_hint);
        }
        binding.emptyHint.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.apisList.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onApiClicked(@NonNull PublicApiCatalog.PublicApi api) {
        showApiDialog(api);
    }

    @Override
    public void onEnableToggled(@NonNull PublicApiCatalog.PublicApi api, boolean enabled) {
        manager.setEnabled(api.id, enabled);
        manager.save();
        adapter.refresh();
        updateEmptyHint();
    }

    private void showApiDialog(@NonNull PublicApiCatalog.PublicApi api) {
        View content = getLayoutInflater().inflate(R.layout.dialog_connector_configure, null);
        var description = content.findViewById<TextView>(R.id.connector_description);
        var fields = content.findViewById<android.widget.LinearLayout>(R.id.credential_fields);
        var emptyNote = content.findViewById<TextView>(R.id.empty_fields_note);
        emptyNote.setVisibility(View.GONE);

        description.setText((api.description == null ? "" : api.description + "\n\n")
                + "Category: " + api.category
                + "\nAuth: " + (api.auth == null || api.auth.isEmpty() ? "No" : api.auth)
                + "\nHTTPS: " + (api.https ? "Yes" : "No")
                + "\nCORS: " + (api.cors == null || api.cors.isEmpty() ? "?" : api.cors));

        TextInputLayout layout = new TextInputLayout(this);
        layout.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        layout.setHint(R.string.public_apis_auth_hint);
        TextInputEditText input = new TextInputEditText(layout.getContext());
        input.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setText(manager.getAuthValue(api.id));
        layout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        layout.addView(input);
        fields.addView(layout);

        var dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(api.name)
                .setView(content)
                .setNegativeButton(R.string.common_word_cancel, (d, which) -> d.dismiss())
                .setNeutralButton(R.string.public_apis_docs, (d, which) -> {
                    if (api.link != null && !api.link.isEmpty()) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(api.link)));
                        } catch (Exception ignored) {
                            // No browser available; nothing to do.
                        }
                    }
                })
                .setPositiveButton(R.string.connectors_save, null)
                .create();

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                manager.setAuthValue(api.id,
                        input.getText() == null ? "" : input.getText().toString().trim());
                if (!manager.isEnabled(api.id)) {
                    manager.setEnabled(api.id, true);
                }
                manager.save();
                adapter.refresh();
                updateEmptyHint();
                dialog.dismiss();
            });
        });
        dialog.show();
    }
}
