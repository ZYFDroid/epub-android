package com.zyfdroid.epub;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.zyfdroid.epub.adapters.FontSelectAdapter;
import com.zyfdroid.epub.utils.BookStorage;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.SpUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fourth page: all reader and application preferences.  The content and behaviour are the same
 * as the old Settings activity, restyled for the Material 3 main screen.
 */
public class SettingsFragment extends Fragment {

    private static final String TAG = "EPUBiumSync";

    private MaterialSwitch swEink;
    private MaterialSwitch swExternalOpen;
    private MaterialSwitch swFullscreen;
    private MaterialSwitch swShowStatusBar;
    private View rowTheme;
    private TextView txtThemeSummary;
    private TextView txtFontSummary;
    @Nullable
    private AlertDialog fontDialog;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Context context = requireContext();
        final SpUtils prefs = SpUtils.getInstance(context);

        swEink = view.findViewById(R.id.swEink);
        swExternalOpen = view.findViewById(R.id.swExternalOpen);
        swFullscreen = view.findViewById(R.id.swFullscreen);
        swShowStatusBar = view.findViewById(R.id.swShowStatusBar);
        rowTheme = view.findViewById(R.id.rowTheme);
        txtThemeSummary = view.findViewById(R.id.txtThemeSummary);
        txtFontSummary = view.findViewById(R.id.txtFontSummary);

        swEink.setChecked(prefs.getEinkMode());
        swExternalOpen.setChecked(prefs.shouldOpenWithExternalReader());
        swFullscreen.setChecked(prefs.getFullscreen());
        swShowStatusBar.setChecked(prefs.getShowStatusBar());
        updateSummaries(prefs);

        swEink.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (prefs.getEinkMode() == isChecked) {
                    return;
                }
                prefs.setEinkMode(isChecked);
                applyThemeAndRebuild(prefs, true);
            }
        });
        swExternalOpen.setOnCheckedChangeListener(
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton buttonView,
                                                 boolean isChecked) {
                        prefs.setOpenWithExternalReader(isChecked);
                    }
                });
        swFullscreen.setOnCheckedChangeListener(
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton buttonView,
                                                 boolean isChecked) {
                        prefs.setFullscreen(isChecked);
                    }
                });
        swShowStatusBar.setOnCheckedChangeListener(
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton buttonView,
                                                 boolean isChecked) {
                        prefs.setShowStatusBar(isChecked);
                    }
                });
        view.findViewById(R.id.rowEink).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                swEink.toggle();
            }
        });
        view.findViewById(R.id.rowFullscreen).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                swFullscreen.toggle();
            }
        });
        view.findViewById(R.id.rowStatusBar).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                swShowStatusBar.toggle();
            }
        });
        view.findViewById(R.id.rowExternal).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                swExternalOpen.toggle();
            }
        });
        rowTheme.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!prefs.getEinkMode()) {
                    showThemeDialog(prefs);
                }
            }
        });
        view.findViewById(R.id.rowFont).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseFont();
            }
        });
        view.findViewById(R.id.rowClearCache).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearCache();
            }
        });
        view.findViewById(R.id.rowSync).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                syncCompletedBooks();
            }
        });
        view.findViewById(R.id.rowAbout).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(requireContext(), AboutActivity.class));
            }
        });
    }

    private void updateSummaries(SpUtils prefs) {
        boolean eink = prefs.getEinkMode();
        rowTheme.setEnabled(!eink);
        rowTheme.setAlpha(eink ? 0.38f : 1f);
        if (eink) {
            txtThemeSummary.setText(R.string.settings_theme_eink_locked);
        } else {
            txtThemeSummary.setText(new int[]{
                    R.string.settings_theme_follow_system,
                    R.string.settings_theme_light,
                    R.string.settings_theme_dark}[prefs.getThemeMode()]);
        }

        String fontUri = prefs.getCustomFontUri();
        if (fontUri == null || fontUri.isEmpty()) {
            txtFontSummary.setText(R.string.settings_font_summary_default);
        } else {
            String name = null;
            try {
                name = BookStorage.getDisplayName(requireContext(), Uri.parse(fontUri));
            } catch (Exception ignored) {
                // The document may have been deleted or its permission revoked.
            }
            if (name == null || name.isEmpty()) {
                txtFontSummary.setText(R.string.settings_font_summary_default);
            } else {
                txtFontSummary.setText(getString(R.string.settings_font_summary_custom, name));
            }
        }
    }

    private void showThemeDialog(final SpUtils prefs) {
        final String[] items = new String[]{
                getString(R.string.settings_theme_follow_system),
                getString(R.string.settings_theme_light),
                getString(R.string.settings_theme_dark)};
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.settings_section_theme)
                .setSingleChoiceItems(items, prefs.getThemeMode(),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                prefs.setThemeMode(which);
                                applyThemeAndRebuild(prefs, false);
                            }
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * Applies the saved app theme.  AppCompat recreates activities itself when the resolved
     * light/dark state changes; switching e-ink while staying light still needs an explicit
     * rebuild because that changes the activity theme resource, not the night mode.
     */
    private void applyThemeAndRebuild(SpUtils prefs, boolean einkChanged) {
        Context context = requireContext();
        boolean wasNight = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        boolean willBeNight = SpUtils.isDarkTheme(context);
        SpUtils.applyAppTheme(context);
        updateSummaries(prefs);
        if (einkChanged && wasNight == willBeNight
                && getActivity() instanceof BookshelfActivity) {
            ((BookshelfActivity) getActivity()).recreateKeepingTab();
        }
    }

    private void clearCache() {
        new MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.setting_clean_cache_message)
                .setPositiveButton(android.R.string.yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialogInterface, int i) {
                        File f = new File(requireContext().getCacheDir(), "book");
                        delFileAndDir(f);
                        f.mkdirs();
                        delFileAndDir(new File(requireContext().getCacheDir(), "fontpreview"));
                        Toast.makeText(requireContext(), R.string.success, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.no, null)
                .show();
    }

    private void chooseFont() {
        Context context = requireContext();
        Uri rootUri = BookStorage.getRootDocumentUri(context);
        if (rootUri == null) {
            Toast.makeText(context, R.string.err_no_library_folder, Toast.LENGTH_SHORT).show();
            return;
        }
        BookStorage.Doc fontDir = BookStorage.findChildDoc(context, rootUri, BookStorage.FONT_FOLDER);
        if (fontDir == null || !fontDir.isDirectory()) {
            Toast.makeText(context, R.string.err_font_file, Toast.LENGTH_SHORT).show();
            return;
        }
        final List<FontSelectAdapter.FontItem> items = new ArrayList<>();
        items.add(new FontSelectAdapter.FontItem(getString(R.string.default_font), "", 0L));
        for (BookStorage.Doc child : BookStorage.listChildren(context, fontDir.getUri())) {
            if (!child.isDirectory() && child.getName().toLowerCase().endsWith(".ttf")) {
                items.add(new FontSelectAdapter.FontItem(
                        child.getName(), child.getUri().toString(), child.getLastModified()));
            }
        }
        if (items.size() == 1) {
            Toast.makeText(context, R.string.err_no_font, Toast.LENGTH_SHORT).show();
            return;
        }
        final SpUtils prefs = SpUtils.getInstance(context);
        String selected = prefs.getCustomFontUri();
        final String selectedUri = selected == null ? "" : selected;

        View content = getLayoutInflater().inflate(R.layout.dialog_font_select, null);
        final RecyclerView list = content.findViewById(R.id.lstFontPreview);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setItemAnimator(null);
        final FontSelectAdapter adapter = new FontSelectAdapter(
                context, items, selectedUri, new FontSelectAdapter.Listener() {
                    @Override
                    public void onFontSelected(@NonNull FontSelectAdapter.FontItem item) {
                        applyFontSelection(item);
                    }
                });
        list.setAdapter(adapter);

        fontDialog = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.fontselect)
                .setView(content)
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(DialogInterface dialog) {
                        fontDialog = null;
                    }
                })
                .create();
        fontDialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface dialog) {
                fitFontListHeight(list, adapter.getItemCount());
            }
        });
        fontDialog.show();
    }

    private void applyFontSelection(FontSelectAdapter.FontItem item) {
        SpUtils prefs = SpUtils.getInstance(requireContext());
        prefs.setCustomFontUri(item.getUri());
        prefs.setShouldClearCache(true);
        // Clear font cache.
        delFileAndDir(new File(requireContext().getCacheDir(), "bvc"));
        updateSummaries(prefs);
        if (fontDialog != null) {
            fontDialog.dismiss();
        }
    }

    /** Caps the font card list at 60% of the screen while fitting it to the number of fonts. */
    private void fitFontListHeight(RecyclerView list, int count) {
        if (count == 0) {
            list.getLayoutParams().height = 0;
            return;
        }
        int width = Math.max(1, (int) (getResources().getDisplayMetrics().widthPixels * 0.8f));
        View prototype = getLayoutInflater().inflate(R.layout.item_font_preview, list, false);
        prototype.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int verticalMargins = 0;
        ViewGroup.LayoutParams params = prototype.getLayoutParams();
        if (params instanceof ViewGroup.MarginLayoutParams) {
            verticalMargins = ((ViewGroup.MarginLayoutParams) params).topMargin
                    + ((ViewGroup.MarginLayoutParams) params).bottomMargin;
        }
        int rowHeight = Math.max(prototype.getMeasuredHeight(), 1) + verticalMargins;
        int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.6f);
        int desired = rowHeight * count + list.getPaddingTop() + list.getPaddingBottom();
        list.getLayoutParams().height = Math.min(desired, maxHeight);
        list.requestLayout();
    }

    private void delFileAndDir(File file) {
        if (file.exists() && file.isDirectory()) {
            File[] files = file.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.isFile()) {
                        f.delete();
                    } else {
                        delFileAndDir(f);
                    }
                    f.delete();
                }
            }
        }
    }

    /** One book that differs between the local library and the completed-books text file. */
    private static class SyncEntry {
        final DBUtils.BookEntry book;
        final String fileName;

        SyncEntry(DBUtils.BookEntry book, String fileName) {
            this.book = book;
            this.fileName = fileName;
        }
    }

    /** The differences found between the local library and the completed-books text file. */
    private static class SyncPlan {
        final List<String> fileLines = new ArrayList<>();
        final List<SyncEntry> localOnly = new ArrayList<>();
        final List<SyncEntry> fileOnly = new ArrayList<>();

        boolean hasChanges() {
            return !localOnly.isEmpty() || !fileOnly.isEmpty();
        }
    }

    private void syncCompletedBooks() {
        final Context appContext = requireContext().getApplicationContext();
        final Activity activity = requireActivity();
        final ProgressDialog progress = ProgressDialog.show(
                requireContext(), null, getString(R.string.sync_reading), true, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                SyncPlan plan = null;
                String error = null;
                try {
                    plan = buildSyncPlan(appContext);
                } catch (Exception e) {
                    e.printStackTrace();
                    Log.e(TAG, "buildSyncPlan failed", e);
                    error = e.getLocalizedMessage();
                }
                final SyncPlan finalPlan = plan;
                final String finalError = error;
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        progress.dismiss();
                        if (!isAdded() || activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }
                        if (finalPlan == null) {
                            Toast.makeText(requireContext(),
                                    getString(R.string.sync_failed, String.valueOf(finalError)),
                                    Toast.LENGTH_LONG).show();
                        } else {
                            showSyncPlanDialog(finalPlan);
                        }
                    }
                });
            }
        }).start();
    }

    /** Must be called from a background thread: it touches the database and the SAF file. */
    private SyncPlan buildSyncPlan(Context ctx) throws IOException {
        long tStart = SystemClock.elapsedRealtime();
        SyncPlan plan = new SyncPlan();
        Uri source = getFinishListFile(ctx, false);
        if (source != null) {
            Set<String> seen = new HashSet<>();
            try (InputStream is = BookStorage.openInputStream(ctx, source);
                 BufferedReader br = new BufferedReader(
                         new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String name = line.trim();
                    if (!name.isEmpty() && seen.add(name)) {
                        plan.fileLines.add(name);
                    }
                }
            }
        }
        long tReadDone = SystemClock.elapsedRealtime();
        Set<String> fileLineSet = new HashSet<>(plan.fileLines);
        List<DBUtils.BookEntry> books = DBUtils.queryBooks("type=? or type=?",
                String.valueOf(DBUtils.BookEntry.TYPE_BOOK),
                String.valueOf(DBUtils.BookEntry.TYPE_BOOK_COMPLETE));
        long tQueryDone = SystemClock.elapsedRealtime();
        Set<String> completedNames = new HashSet<>();
        Map<String, DBUtils.BookEntry> unfinished = new HashMap<>();
        for (DBUtils.BookEntry be : books) {
            String name = BookStorage.virtualFileName(be.getPath());
            if (name == null || name.isEmpty()) {
                continue;
            }
            if (be.getType() == DBUtils.BookEntry.TYPE_BOOK_COMPLETE) {
                if (completedNames.add(name) && !fileLineSet.contains(name)) {
                    plan.localOnly.add(new SyncEntry(be, name));
                }
            } else if (!unfinished.containsKey(name)) {
                unfinished.put(name, be);
            }
        }
        for (String name : plan.fileLines) {
            if (completedNames.contains(name)) {
                // Same state on both sides, nothing to show.
                continue;
            }
            DBUtils.BookEntry be = unfinished.get(name);
            if (be != null) {
                plan.fileOnly.add(new SyncEntry(be, name));
            }
        }
        long tEnd = SystemClock.elapsedRealtime();
        Log.i(TAG, "scan: fileLines=" + plan.fileLines.size()
                + ", books=" + books.size()
                + ", localOnly=" + plan.localOnly.size()
                + ", fileOnly=" + plan.fileOnly.size()
                + ", readMs=" + (tReadDone - tStart)
                + ", queryMs=" + (tQueryDone - tReadDone)
                + ", diffMs=" + (tEnd - tQueryDone)
                + ", totalMs=" + (tEnd - tStart));
        return plan;
    }

    private void showSyncPlanDialog(final SyncPlan plan) {
        View content = getLayoutInflater().inflate(R.layout.dialog_sync_completed, null);
        TextView txtSummary = content.findViewById(R.id.txtSyncSummary);
        TextView txtLocalHeader = content.findViewById(R.id.txtSyncLocalHeader);
        TextView txtFileHeader = content.findViewById(R.id.txtSyncFileHeader);
        ListView lstRows = content.findViewById(R.id.lstSyncRows);

        txtLocalHeader.setText(getString(R.string.sync_local_header, plan.localOnly.size()));
        txtFileHeader.setText(getString(R.string.sync_file_header, plan.fileOnly.size()));
        String summary = plan.hasChanges()
                ? getString(R.string.sync_summary)
                : getString(R.string.sync_nothing);
        txtSummary.setText(summary);

        SyncPlanAdapter adapter = new SyncPlanAdapter(plan);
        lstRows.setAdapter(adapter);
        fitTableHeight(lstRows, adapter);

        final androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.sync_title)
                .setView(content)
                .setPositiveButton(R.string.sync_merge, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        applySyncPlan(plan);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        Button positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (positive != null) {
            positive.setEnabled(plan.hasChanges());
        }
    }

    /** Gives the list a height that fits the rows but never takes over the whole screen. */
    private void fitTableHeight(ListView list, SyncPlanAdapter adapter) {
        int count = adapter.getCount();
        if (count == 0) {
            list.getLayoutParams().height = 0;
            return;
        }
        int width = Math.max(1, (int) (getResources().getDisplayMetrics().widthPixels * 0.8f));
        View prototype = adapter.getView(0, null, list);
        prototype.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int rowHeight = Math.max(prototype.getMeasuredHeight(), 1);
        int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.42f);
        int desired = rowHeight * count + Math.max(0, count - 1) * list.getDividerHeight();
        list.getLayoutParams().height = Math.min(desired, Math.max(maxHeight, rowHeight));
    }

    /** Writes the merged list back to the text file and applies the file entries locally. */
    private void applySyncPlan(final SyncPlan plan) {
        if (!plan.hasChanges()) {
            return;
        }
        final Context appContext = requireContext().getApplicationContext();
        final Activity activity = requireActivity();
        final ProgressDialog progress = ProgressDialog.show(
                requireContext(), null, getString(R.string.sync_saving), true, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = null;
                long tStart = SystemClock.elapsedRealtime();
                long fileMs = -1;
                long dbMs = -1;
                try {
                    Uri target = getFinishListFile(appContext, true);
                    Set<String> merged = new LinkedHashSet<>(plan.fileLines);
                    for (SyncEntry entry : plan.localOnly) {
                        merged.add(entry.fileName);
                    }
                    StringBuilder sb = new StringBuilder();
                    for (String name : merged) {
                        sb.append(name).append('\n');
                    }
                    try (OutputStream os = BookStorage.openOutputStream(appContext, target)) {
                        os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                        os.flush();
                    }
                    long tFileDone = SystemClock.elapsedRealtime();
                    fileMs = tFileDone - tStart;
                    for (SyncEntry entry : plan.fileOnly) {
                        DBUtils.execSql("update library set type=? where uuid=?",
                                DBUtils.BookEntry.TYPE_BOOK_COMPLETE, entry.book.getUUID());
                    }
                    dbMs = SystemClock.elapsedRealtime() - tFileDone;
                } catch (Exception e) {
                    e.printStackTrace();
                    Log.e(TAG, "applySyncPlan failed", e);
                    error = e.getLocalizedMessage();
                }
                Log.i(TAG, "apply: fileLines=" + plan.fileLines.size()
                        + ", localOnly=" + plan.localOnly.size()
                        + ", fileOnly=" + plan.fileOnly.size()
                        + ", fileMs=" + fileMs
                        + ", dbMs=" + dbMs
                        + ", totalMs=" + (SystemClock.elapsedRealtime() - tStart));
                final String finalError = error;
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        progress.dismiss();
                        if (!isAdded() || activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }
                        if (finalError == null) {
                            Toast.makeText(requireContext(),
                                    R.string.sync_done, Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(requireContext(),
                                    getString(R.string.sync_failed, String.valueOf(finalError)),
                                    Toast.LENGTH_LONG).show();
                        }
                        if (getActivity() instanceof BookshelfActivity) {
                            ((BookshelfActivity) getActivity()).refreshAllTabs();
                        }
                    }
                });
            }
        }).start();
    }

    /** Two column table: local library entries on the left, text file entries on the right. */
    private final class SyncPlanAdapter extends BaseAdapter {
        private final SyncPlan plan;

        SyncPlanAdapter(SyncPlan plan) {
            this.plan = plan;
        }

        @Override
        public int getCount() {
            return Math.max(plan.localOnly.size(), plan.fileOnly.size());
        }

        @Override
        public Object getItem(int position) {
            return position;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView != null
                    ? convertView
                    : getLayoutInflater().inflate(R.layout.adapter_sync_row, parent, false);
            TextView left = row.findViewById(R.id.txtSyncLeft);
            TextView right = row.findViewById(R.id.txtSyncRight);
            left.setText(position < plan.localOnly.size()
                    ? plan.localOnly.get(position).book.getDisplayName() : "");
            right.setText(position < plan.fileOnly.size()
                    ? plan.fileOnly.get(position).book.getDisplayName() : "");
            return row;
        }
    }

    /** Finds the completed-books list file in the library root, creating it when asked to. */
    private Uri getFinishListFile(Context ctx, boolean create) throws IOException {
        Uri rootUri = BookStorage.getRootDocumentUri(ctx);
        if (rootUri == null) {
            throw new IOException(ctx.getString(R.string.err_no_library_folder));
        }
        String name = ctx.getString(R.string.filename_complete_reading);
        Uri existing = BookStorage.findChild(ctx, rootUri, name);
        if (existing != null) {
            return existing;
        }
        if (!create) {
            return null;
        }
        return BookStorage.createFile(ctx, rootUri, "text/plain", name);
    }

}
