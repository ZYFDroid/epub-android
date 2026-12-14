package com.zyfdroid.epub;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.zyfdroid.epub.utils.BookStorage;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.EpubUtils;
import com.zyfdroid.epub.utils.SpUtils;

/**
 * Entry point. Shows the privacy/permission notice and asks the user to pick the library folder
 * through the Storage Access Framework when no usable library is configured yet.
 */
public class SplashActivity extends AppCompatActivity {

    private static final int REQUEST_LIBRARY_FOLDER = 42;

    private static final int FOLDER_PICKER_FLAGS =
            Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;

    Handler hWnd = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (BookStorage.isConfigured(this)) {
            jump(false);
        } else {
            showLibraryDialog();
        }
    }

    public void showLibraryDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.privacy_title)
                .setMessage(R.string.privacy_message)
                .setPositiveButton(R.string.privacy_choose_folder, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        selectLibraryFolder();
                    }
                })
                .setNeutralButton(R.string.privacy_later, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finish();
                    }
                })
                .setNegativeButton(R.string.privacy_disagree, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finish();
                    }
                })
                .setCancelable(false)
                .show();
    }

    private void selectLibraryFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(FOLDER_PICKER_FLAGS);
        try {
            startActivityForResult(intent, REQUEST_LIBRARY_FOLDER);
        } catch (ActivityNotFoundException ex) {
            Toast.makeText(this, R.string.err_no_folder_picker, Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_LIBRARY_FOLDER) {
            return;
        }
        Uri treeUri = (resultCode == RESULT_OK && data != null) ? data.getData() : null;
        if (treeUri == null) {
            Toast.makeText(this, R.string.err_no_library_folder, Toast.LENGTH_SHORT).show();
            showLibraryDialog();
            return;
        }
        try {
            BookStorage.persistPermissions(this, treeUri);
        } catch (SecurityException ex) {
            ex.printStackTrace();
            Toast.makeText(this, R.string.err_no_library_folder, Toast.LENGTH_SHORT).show();
            showLibraryDialog();
            return;
        }
        boolean libraryChanged = !treeUri.toString().equals(SpUtils.getInstance(this).getLibraryTreeUri());
        if (libraryChanged) {
            // Book uuids are derived from their document uri, so entries of another folder (or of
            // the old direct file storage) are meaningless from now on.
            DBUtils.clearLibrary();
            SpUtils.getInstance(this).clearDesktopSlots();
            EpubUtils.clearCoverCache();
        }
        SpUtils.getInstance(this).setLibraryTreeUri(treeUri.toString());
        DBUtils.execSql("update library set path=? where uuid=?",
                BookStorage.VIRTUAL_ROOT, DBUtils.BookEntry.ROOT_UUID);
        jump(libraryChanged);
    }

    public void jump(final boolean promptScan) {
        hWnd.postDelayed(new Runnable() {
            @Override
            public void run() {
                Intent intent = new Intent(SplashActivity.this, BookshelfActivity.class);
                intent.putExtra(BookshelfActivity.EXTRA_PROMPT_SCAN, promptScan);
                startActivity(intent);
                overridePendingTransition(R.anim.anim_splash_fadein, R.anim.anim_splash_fadeout);
                finish();
            }
        }, 440);
    }
}
