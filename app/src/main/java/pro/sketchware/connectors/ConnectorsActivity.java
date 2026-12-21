package pro.sketchware.connectors;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.besome.sketch.lib.base.BaseAppCompatActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import pro.sketchware.R;
import pro.sketchware.databinding.ActivityConnectorsBinding;
import pro.sketchware.databinding.DialogConnectorConfigureBinding;

/**
 * Cloud Connectors manager: enable/disable built-in integrations and store
 * their credentials (sealed with {@link SecureVault} on disk). Mirrors the
 * Library Manager's look so it feels native to the app.
 */
public class ConnectorsActivity extends BaseAppCompatActivity
        implements ConnectorsAdapter.OnConnectorActionListener {

    public static final String EXTRA_SC_ID = "sc_id";

    private static final int MENU_PUBLIC_APIS = 100;

    private ActivityConnectorsBinding binding;
    private ConnectorManager manager;
    private ConnectorsAdapter adapter;
    private String sc_id;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityConnectorsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        sc_id = getIntent().getStringExtra(EXTRA_SC_ID);
        if (sc_id == null) {
            finish();
            return;
        }
        manager = ConnectorManager.load(sc_id);

        var toolbar = binding.toolbar.toolbar;
        binding.toolbar.layoutMainLogo.setVisibility(View.GONE);
        setSupportActionBar(toolbar);
        Objects.requireNonNull(getSupportActionBar()).setTitle(R.string.connectors_title);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        adapter = new ConnectorsAdapter(manager, this);
        binding.connectorsList.setLayoutManager(new LinearLayoutManager(this));
        binding.connectorsList.setAdapter(adapter);
    }

    @Override
    public void onConnectorClicked(@NonNull ConnectorCatalog.Connector connector) {
        showConfigureDialog(connector);
    }

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        menu.add(0, MENU_PUBLIC_APIS, 0, R.string.connectors_public_apis)
                .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_NEVER);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == MENU_PUBLIC_APIS) {
            Intent intent = new Intent(this, PublicApisActivity.class);
            intent.putExtra(EXTRA_SC_ID, sc_id);
            startActivity(intent);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onEnableToggled(@NonNull ConnectorCatalog.Connector connector, boolean enabled) {
        manager.setEnabled(connector.id, enabled);
        manager.save();
    }

    private void showConfigureDialog(@NonNull ConnectorCatalog.Connector connector) {
        DialogConnectorConfigureBinding dialogBinding =
                DialogConnectorConfigureBinding.inflate(getLayoutInflater());
        dialogBinding.connectorDescription.setText(connector.description);

        List<EditText> inputs = new ArrayList<>();
        if (connector.credentialFields.isEmpty()) {
            dialogBinding.emptyFieldsNote.setVisibility(View.VISIBLE);
        }
        for (ConnectorCatalog.CredentialField field : connector.credentialFields) {
            TextInputLayout layout = new TextInputLayout(this);
            layout.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            layout.setHint(field.label == null || field.label.isEmpty() ? field.id : field.label);
            if (field.hint != null && !field.hint.isEmpty()) {
                layout.setHelperText(field.hint);
            }

            TextInputEditText input = new TextInputEditText(layout.getContext());
            input.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            input.setSingleLine(true);
            input.setText(manager.getValue(connector.id, field.id));
            if (field.secret) {
                input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                layout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
            } else {
                input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            }
            layout.addView(input);
            dialogBinding.credentialFields.addView(layout);
            inputs.add(input);
        }

        var dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(connector.name)
                .setView(dialogBinding.getRoot())
                .setNegativeButton(R.string.common_word_cancel, (d, which) -> d.dismiss())
                .setNeutralButton(R.string.connectors_docs, (d, which) -> {
                    if (connector.docsUrl != null && !connector.docsUrl.isEmpty()) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(connector.docsUrl)));
                        } catch (Exception ignored) {
                            // No browser available; nothing to do.
                        }
                    }
                })
                .setPositiveButton(R.string.connectors_save, null)
                .create();

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                for (int i = 0; i < connector.credentialFields.size(); i++) {
                    ConnectorCatalog.CredentialField field = connector.credentialFields.get(i);
                    EditText input = inputs.get(i);
                    manager.setValue(connector.id, field.id,
                            input.getText() == null ? "" : input.getText().toString().trim());
                }
                manager.save();
                if (!manager.isEnabled(connector.id)) {
                    manager.setEnabled(connector.id, true);
                    manager.save();
                    adapter.rebuild();
                }
                dialog.dismiss();
            });
        });
        dialog.show();
    }
}
