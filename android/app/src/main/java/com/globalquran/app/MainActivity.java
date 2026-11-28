package com.globalquran.app;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;
import com.globalquran.app.widget.GqStorePlugin;

public class MainActivity extends BridgeActivity {
    @Override public void onCreate(Bundle savedInstanceState) {
        registerPlugin(GqStorePlugin.class);   // the reader's bridge to the home screen widgets and the car player
        super.onCreate(savedInstanceState);
    }
}
