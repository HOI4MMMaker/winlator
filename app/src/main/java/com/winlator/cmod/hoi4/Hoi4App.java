package com.winlator.cmod.hoi4;

import android.app.Application;

/** Installs the crash reporter before any launcher screen starts. */
public class Hoi4App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Hoi4Crash.install(this);
    }
}
