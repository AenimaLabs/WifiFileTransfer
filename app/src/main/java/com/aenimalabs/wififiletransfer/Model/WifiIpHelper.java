package com.aenimalabs.wififiletransfer.Model;

import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import java.util.Locale;

public class WifiIpHelper {

    private WifiIpHelper(){}

    public static String getLocalIpv4 (Context context) {
        WifiManager wifiManager = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wifiManager == null) {
            return "0.0.0.0";
        }

        WifiInfo wifiInfo = wifiManager.getConnectionInfo();
        if (wifiInfo == null) {
            return "0.0.0.0";
        }

        int ip = wifiInfo.getIpAddress();
        if (ip == 0) {
            return "0.0.0.0";
        }

        return (ip & 0xff) + "." + (ip >> 8 & 0xff) + "." +
                        (ip >> 16 & 0xff) + "." +
                                (ip >> 24 & 0xff);
    }
}
