package com.srcreation.appcloner;

import android.app.Application;
import android.content.Context;
import com.srcreation.appcloner.engine.EngineBootstrap;

public final class ClonerApplication extends Application {
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        EngineBootstrap.INSTANCE.attach(base);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        EngineBootstrap.INSTANCE.initialize();
    }
}
