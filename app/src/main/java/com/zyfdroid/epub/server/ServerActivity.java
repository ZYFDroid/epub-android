package com.zyfdroid.epub.server;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.zyfdroid.epub.BookshelfActivity;

/**
 * Compatibility entry point for old notifications and shortcuts.  The reading server is now the
 * third page of the main screen.
 */
public class ServerActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = new Intent(this, BookshelfActivity.class);
        intent.putExtra(BookshelfActivity.EXTRA_OPEN_TAB, BookshelfActivity.TAB_SERVER);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }
}
