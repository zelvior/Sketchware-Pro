package pro.sketchware.connectors;

import android.content.Context;

import androidx.annotation.Nullable;

import com.besome.sketch.beans.ProjectLibraryBean;
import com.besome.sketch.editor.manage.library.LibraryItemView;

import java.util.List;

import pro.sketchware.R;

/**
 * "Cloud Connectors" row in the Library Manager, styled like the built-in
 * library items (status, title, description).
 */
public class CloudConnectorsLibraryItemView extends LibraryItemView {

    private final String sc_id;

    public CloudConnectorsLibraryItemView(Context context, String sc_id) {
        super(context);
        this.sc_id = sc_id;
    }

    @Override
    public void setData(@Nullable ProjectLibraryBean projectLibraryBean) {
        ConnectorManager manager = ConnectorManager.load(sc_id);
        List<String> enabled = manager.getEnabledIds();
        boolean anyEnabled = !enabled.isEmpty();

        icon.setImageResource(R.drawable.ic_mtrl_firebase_cloud);
        title.setText(R.string.connectors_title);
        description.setText(anyEnabled
                ? context.getString(R.string.connectors_description)
                : context.getString(R.string.connectors_disabled));
        enabled.setText(anyEnabled ? "ON" : "OFF");
        enabled.setSelected(anyEnabled);
    }
}
