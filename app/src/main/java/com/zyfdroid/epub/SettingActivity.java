package com.zyfdroid.epub;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import android.os.Bundle;
import android.view.View;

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
import java.util.HashSet;
import java.util.List;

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

    public void exportComplete(View view) {
        importComplete(view);
        List<DBUtils.BookEntry> books = DBUtils.queryBooks("type=2");
        try {
            Uri target = getFinishListFile(true);
            StringBuilder sb = new StringBuilder();
            for (DBUtils.BookEntry be : books) {
                sb.append(bookFileName(be)).append('\n');
            }
            try (OutputStream os = BookStorage.openOutputStream(this, target)) {
                os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                os.flush();
            }
            Toast.makeText(this, R.string.success, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Error: "+e.getLocalizedMessage(), Toast.LENGTH_SHORT).show();
        }
    }


    public void importComplete(View view) {

        try {
            Uri source = getFinishListFile(false);
            if(source == null){
                Toast.makeText(this, "File not found", Toast.LENGTH_SHORT).show();
                return;
            }
            HashSet<String> readedBooks = new HashSet<>();
            try (InputStream is = BookStorage.openInputStream(this, source);
                 BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null){
                    if(!line.trim().isEmpty()){
                        readedBooks.add(line);
                    }
                }
            }
            List<DBUtils.BookEntry> books = DBUtils.queryBooks("type=0");
            for (DBUtils.BookEntry be : books) {
                if(readedBooks.contains(bookFileName(be))){
                    DBUtils.execSql("update library set type=2 where uuid=?",be.getUUID());
                }
            }

            Toast.makeText(this, R.string.success, Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            e.printStackTrace();
            Toast.makeText(this, "Error: "+e.getLocalizedMessage(), Toast.LENGTH_SHORT).show();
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
