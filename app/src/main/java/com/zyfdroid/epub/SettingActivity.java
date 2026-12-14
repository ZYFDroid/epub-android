package com.zyfdroid.epub;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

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

public class SettingActivity extends AppCompatActivity {

    CheckBox chkOpenExternal;
    CheckBox chkAllowNight;
    CheckBox chkEink;
    CheckBox chkFullscreen;
    CheckBox chkShowStatusBar;

    RadioGroup readingThemes;
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_setting);
        chkOpenExternal = findViewById(R.id.chkExternalOpen);
        chkOpenExternal.setChecked(SpUtils.getInstance(this).shouldOpenWithExternalReader());
        readingThemes = findViewById(R.id.radNightModes);

        readingThemes.check(new int[]{
                R.id.chkReadingNightFollowSystem,
                R.id.chkReadingNightAlwaysLight,
                R.id.chkReadingNightAlwaysDark}
                [SpUtils.getInstance(this).getNightMode()]);
        readingThemes.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if(checkedId == R.id.chkReadingNightFollowSystem){SpUtils.getInstance(SettingActivity.this).setNightMode(0);}
                if(checkedId == R.id.chkReadingNightAlwaysLight){SpUtils.getInstance(SettingActivity.this).setNightMode(1);}
                if(checkedId == R.id.chkReadingNightAlwaysDark){SpUtils.getInstance(SettingActivity.this).setNightMode(2);}
            }
        });
        chkEink = findViewById(R.id.chkEink);
        chkEink.setChecked(SpUtils.getInstance(this).getEinkMode());
        chkFullscreen = findViewById(R.id.chkFullscreen);
        chkShowStatusBar = findViewById(R.id.chkShowStatusBar);

        chkFullscreen.setChecked(SpUtils.getInstance(this).getFullscreen());
        chkShowStatusBar.setChecked(SpUtils.getInstance(this).getShowStatusBar());

        chkOpenExternal.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                SpUtils.getInstance(SettingActivity.this).setOpenWithExternalReader(isChecked);
            }
        });

        chkEink.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                SpUtils.getInstance(SettingActivity.this).setEinkMode(isChecked);
            }
        });

        chkFullscreen.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                SpUtils.getInstance(SettingActivity.this).setFullscreen(isChecked);
            }
        });

        chkShowStatusBar.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                SpUtils.getInstance(SettingActivity.this).setShowStatusBar(isChecked);
            }
        });
    }

    public void clearCache(View view) {
        new AlertDialog.Builder(this).setMessage(R.string.setting_clean_cache_message).setPositiveButton(android.R.string.yes, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialogInterface, int i) {
                File f = new File(getCacheDir(),"book");
                delFileAndDir(f);
                f.mkdirs();
                Toast.makeText(SettingActivity.this, "清除成功。", Toast.LENGTH_SHORT).show();
            }
        }).setNegativeButton(android.R.string.no,null).create().show();
    }

    public static void gotoAppDetailIntent(Activity activity) {
        Intent intent = new Intent();
        intent.setAction(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + activity.getPackageName()));
        activity.startActivity(intent);
    }

    public void chooseFont(View view) {
        Uri rootUri = BookStorage.getRootDocumentUri(this);
        if(rootUri == null){
            Toast.makeText(this, R.string.err_no_library_folder, Toast.LENGTH_SHORT).show();
            return;
        }
        BookStorage.Doc fontDir = BookStorage.findChildDoc(this, rootUri, BookStorage.FONT_FOLDER);
        if(fontDir == null || !fontDir.isDirectory()){
            Toast.makeText(this, R.string.err_font_file, Toast.LENGTH_SHORT).show();
            return;
        }
        final List<BookStorage.Doc> fonts = new ArrayList<>();
        for (BookStorage.Doc child : BookStorage.listChildren(this, fontDir.getUri())) {
            if(!child.isDirectory() && child.getName().toLowerCase().endsWith(".ttf")){
                fonts.add(child);
            }
        }
        if(fonts.isEmpty()){
            Toast.makeText(this, R.string.err_no_font, Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] options = new String[fonts.size()+1];
        options[0] = getString(R.string.default_font);
        for (int i = 0; i < fonts.size(); i++) {
            options[i+1] = fonts.get(i).getName();
        }
        new AlertDialog.Builder(this).setTitle(getString(R.string.fontselect)).setItems(options, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if(which==0){
                    SpUtils.getInstance(SettingActivity.this).setCustomFontUri("");
                }
                else{
                    SpUtils.getInstance(SettingActivity.this).setCustomFontUri(fonts.get(which-1).getUri().toString());
                }
                SpUtils.getInstance(SettingActivity.this).setShouldClearCache(true);
                //Clear font cache
                delFileAndDir(new File(getCacheDir(),"bvc"));
            }
        }).setCancelable(true).create().show();
    }

    private void delFileAndDir(File file){
        if(file.exists()&&file.isDirectory()){
            File[] files = file.listFiles();
            for(File f:files){
                if(f.isFile()){
                    f.delete();
                }else {
                    delFileAndDir(f);
                }
                f.delete();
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
        /** Entries of the text file, in file order. */
        final List<String> fileLines = new ArrayList<>();
        /** Finished locally but missing in the text file: written into the file on merge. */
        final List<SyncEntry> localOnly = new ArrayList<>();
        /** Finished in the text file but not locally: marked as completed on merge. */
        final List<SyncEntry> fileOnly = new ArrayList<>();

        boolean hasChanges() {
            return !localOnly.isEmpty() || !fileOnly.isEmpty();
        }
    }

    /**
     * Reads the database and the completed-books text file in the background, then asks the user
     * which direction the differences should be merged in.
     */
    public void syncCompletedBooks(View view) {
        final ProgressDialog progress = ProgressDialog.show(
                this, null, getString(R.string.sync_reading), true, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                SyncPlan plan = null;
                String error = null;
                try {
                    plan = buildSyncPlan();
                } catch (Exception e) {
                    e.printStackTrace();
                    error = e.getLocalizedMessage();
                }
                final SyncPlan finalPlan = plan;
                final String finalError = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        progress.dismiss();
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        if (finalPlan == null) {
                            Toast.makeText(SettingActivity.this,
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
    private SyncPlan buildSyncPlan() throws IOException {
        SyncPlan plan = new SyncPlan();
        Uri source = getFinishListFile(false);
        if (source != null) {
            Set<String> seen = new HashSet<>();
            try (InputStream is = BookStorage.openInputStream(this, source);
                 BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String name = line.trim();
                    if (!name.isEmpty() && seen.add(name)) {
                        plan.fileLines.add(name);
                    }
                }
            }
        }
        Set<String> fileLineSet = new HashSet<>(plan.fileLines);
        Set<String> completedNames = new HashSet<>();
        for (DBUtils.BookEntry be : DBUtils.queryBooks("type=?", String.valueOf(DBUtils.BookEntry.TYPE_BOOK_COMPLETE))) {
            String name = bookFileName(be);
            if (name.isEmpty() || !completedNames.add(name)) {
                continue;
            }
            if (!fileLineSet.contains(name)) {
                plan.localOnly.add(new SyncEntry(be, name));
            }
        }
        Map<String, DBUtils.BookEntry> unfinished = new HashMap<>();
        for (DBUtils.BookEntry be : DBUtils.queryBooks("type=?", String.valueOf(DBUtils.BookEntry.TYPE_BOOK))) {
            String name = bookFileName(be);
            if (!name.isEmpty() && !unfinished.containsKey(name)) {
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
        return plan;
    }

    private void showSyncPlanDialog(final SyncPlan plan) {
        View content = getLayoutInflater().inflate(R.layout.dialog_sync_completed, null);
        TextView txtSummary = (TextView) content.findViewById(R.id.txtSyncSummary);
        TextView txtLocalHeader = (TextView) content.findViewById(R.id.txtSyncLocalHeader);
        TextView txtFileHeader = (TextView) content.findViewById(R.id.txtSyncFileHeader);
        ListView lstRows = (ListView) content.findViewById(R.id.lstSyncRows);

        txtLocalHeader.setText(getString(R.string.sync_local_header, plan.localOnly.size()));
        txtFileHeader.setText(getString(R.string.sync_file_header, plan.fileOnly.size()));
        String summary = plan.hasChanges()
                ? getString(R.string.sync_summary)
                : getString(R.string.sync_nothing);
        txtSummary.setText(summary);

        SyncPlanAdapter adapter = new SyncPlanAdapter(plan);
        lstRows.setAdapter(adapter);
        fitTableHeight(lstRows, adapter);

        AlertDialog dialog = new AlertDialog.Builder(this)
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
        final ProgressDialog progress = ProgressDialog.show(
                this, null, getString(R.string.sync_saving), true, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = null;
                try {
                    Uri target = getFinishListFile(true);
                    Set<String> merged = new LinkedHashSet<>(plan.fileLines);
                    for (SyncEntry entry : plan.localOnly) {
                        merged.add(entry.fileName);
                    }
                    StringBuilder sb = new StringBuilder();
                    for (String name : merged) {
                        sb.append(name).append('\n');
                    }
                    try (OutputStream os = BookStorage.openOutputStream(SettingActivity.this, target)) {
                        os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                        os.flush();
                    }
                    for (SyncEntry entry : plan.fileOnly) {
                        DBUtils.execSql("update library set type=2 where uuid=?", entry.book.getUUID());
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                    error = e.getLocalizedMessage();
                }
                final String finalError = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        progress.dismiss();
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        if (finalError == null) {
                            Toast.makeText(SettingActivity.this, R.string.sync_done, Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(SettingActivity.this,
                                    getString(R.string.sync_failed, String.valueOf(finalError)),
                                    Toast.LENGTH_LONG).show();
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
            TextView left = (TextView) row.findViewById(R.id.txtSyncLeft);
            TextView right = (TextView) row.findViewById(R.id.txtSyncRight);
            left.setText(position < plan.localOnly.size()
                    ? plan.localOnly.get(position).book.getDisplayName() : "");
            right.setText(position < plan.fileOnly.size()
                    ? plan.fileOnly.get(position).book.getDisplayName() : "");
            return row;
        }
    }

    /** Finds the completed-books list file in the library root, creating it when asked to. */
    private Uri getFinishListFile(boolean create) throws IOException {
        Uri rootUri = BookStorage.getRootDocumentUri(this);
        if(rootUri == null){
            throw new IOException(getString(R.string.err_no_library_folder));
        }
        String name = getString(R.string.filename_complete_reading);
        Uri existing = BookStorage.findChild(this, rootUri, name);
        if(existing != null){
            return existing;
        }
        if(!create){
            return null;
        }
        return BookStorage.createFile(this, rootUri, "text/plain", name);
    }

    /** The file name of a book, which is what the completed-books list stores. */
    private String bookFileName(DBUtils.BookEntry be) {
        String path = be.getPath();
        if(path == null){
            return "";
        }
        if(path.startsWith("content://")){
            String displayName = BookStorage.getDisplayName(this, Uri.parse(path));
            if(displayName != null && !displayName.isEmpty()){
                return displayName;
            }
        }
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 ? path.substring(slash + 1) : path;
    }
}
