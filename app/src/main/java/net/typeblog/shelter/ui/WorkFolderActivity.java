package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.AutoFolders;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// A folder of work apps over the home screen, opened by its home-screen shortcut: for launchers
// that have no work tab. Tapping an app unfreezes and opens it, like Shelter's own shortcuts
// (with the same lock, if one is set).
public class WorkFolderActivity extends Activity {
    public static final String ACTION_OPEN = "net.typeblog.shelter.plus.AUTO.OPEN_FOLDER";
    public static final String EXTRA_FOLDER = "folder";

    private final Map<String, Bitmap> mIcons = new HashMap<>();
    private BaseAdapter mAdapter;
    private AlertDialog mDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String id = getIntent().getStringExtra(EXTRA_FOLDER);
        if (id == null) id = AutoFolders.ALL;
        String name = AutoFolders.name(this, id);
        if (name == null) {
            Toast.makeText(this, R.string.auto_folder_gone, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        final List<AutoFolders.Entry> apps = AutoFolders.entries(this, id);
        // The framework dialog: this screen has a plain translucent theme
        Context themed = new android.view.ContextThemeWrapper(this, ListStyle.dialogTheme(this));
        AlertDialog.Builder builder = new AlertDialog.Builder(this, ListStyle.dialogTheme(this))
                .setTitle(name)
                .setOnDismissListener(d -> finish());
        if (apps.isEmpty()) {
            mDialog = builder.setMessage(R.string.auto_folder_empty).setPositiveButton(android.R.string.ok, null).show();
            return;
        }

        GridView grid = new GridView(themed);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(ListStyle.dp(this, 84));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(ListStyle.dp(this, 12));
        int pad = ListStyle.dp(this, 12);
        grid.setPadding(pad, pad, pad, pad);
        mAdapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return apps.size();
            }

            @Override
            public Object getItem(int position) {
                return apps.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout cell = (LinearLayout) convertView;
                if (cell == null) {
                    cell = new LinearLayout(themed);
                    cell.setOrientation(LinearLayout.VERTICAL);
                    cell.setGravity(Gravity.CENTER_HORIZONTAL);
                    ImageView image = new ImageView(themed);
                    int size = ListStyle.dp(WorkFolderActivity.this, 52);
                    cell.addView(image, new LinearLayout.LayoutParams(size, size));
                    TextView text = new TextView(themed);
                    text.setTextSize(12);
                    text.setGravity(Gravity.CENTER_HORIZONTAL);
                    text.setMaxLines(2);
                    text.setEllipsize(TextUtils.TruncateAt.END);
                    cell.addView(text, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                AutoFolders.Entry app = apps.get(position);
                ImageView image = (ImageView) cell.getChildAt(0);
                Bitmap icon = mIcons.get(app.pkg);
                if (icon != null) image.setImageBitmap(icon);
                else image.setImageResource(R.mipmap.ic_freeze);
                ((TextView) cell.getChildAt(1)).setText(app.label);
                cell.setContentDescription(app.label);
                return cell;
            }
        };
        grid.setAdapter(mAdapter);
        grid.setOnItemClickListener((parent, view, position, rowId) -> launch(apps.get(position).pkg));
        mDialog = builder.setView(grid).setNegativeButton(android.R.string.cancel, null).show();

        // Icons come from files and packages: read them away from the screen's thread
        new Thread(() -> {
            Map<String, Bitmap> icons = new HashMap<>();
            for (AutoFolders.Entry app : apps) {
                Bitmap icon = AutoFolders.icon(getApplicationContext(), app.pkg);
                if (icon != null) icons.put(app.pkg, icon);
            }
            runOnUiThread(() -> {
                mIcons.putAll(icons);
                mAdapter.notifyDataSetChanged();
            });
        }).start();
    }

    @Override
    protected void onDestroy() {
        // Turned or closed by the system: the dialog goes with the screen
        if (mDialog != null && mDialog.isShowing()) {
            mDialog.setOnDismissListener(null);
            mDialog.dismiss();
        }
        super.onDestroy();
    }

    private void launch(String pkg) {
        Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH);
        launch.setComponent(new ComponentName(this, DummyActivity.class));
        launch.putExtra("packageName", pkg);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(launch);
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
        }
        // Closing the folder finishes this screen
        if (mDialog != null) mDialog.dismiss();
        else finish();
    }
}
