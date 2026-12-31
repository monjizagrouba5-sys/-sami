package com.eni.oxide.overlay;

import android.app.Activity;
import android.os.Bundle;

public class MainActivity extends Activity {
    static {
        try {
            System.loadLibrary("menu");
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }
}
package com.eni.oxide.overlay;

import android.app.Activity;
import android.os.Bundle;

public class MainActivity extends Activity {
    static {
        try {
            System.loadLibrary("menu");
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }
}
