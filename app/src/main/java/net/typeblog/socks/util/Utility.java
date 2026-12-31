package net.typeblog.socks.util;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.TransportInfo;
import android.net.VpnTransportInfo;
import android.os.Build;
import android.service.quicksettings.TileService;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;
import java.util.List;

import net.typeblog.socks.R;
import net.typeblog.socks.SocksVpnService;
import static net.typeblog.socks.util.Constants.*;

public class Utility {
    private static final String TAG = Utility.class.getSimpleName();

    // The VPN service runs in its own process (":vpn"), so the Quick
    // Settings tile in the main process cannot rely on binding to it
    // in time for a click. A flag file in the app's private directory
    // is a simple, reliable cross-process running-state marker.
    private static File runningFlagFile(Context context) {
        return new File(context.getFilesDir(), "vpn_running.flag");
    }

    public static void setVpnRunning(Context context, boolean running) {
        File flag = runningFlagFile(context);
        try {
            if (running) {
                if (!flag.exists() && !flag.createNewFile()) {
                    Log.w(TAG, "failed to create running flag");
                }
            } else if (flag.exists() && !flag.delete()) {
                Log.w(TAG, "failed to delete running flag");
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /** Whether the VPN service object still exists in its ":vpn" process. */
    @SuppressWarnings("deprecation")
    public static boolean isVpnServiceAlive(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }
        try {
            // Since Android 8 this only returns services belonging to
            // this app, which is exactly what we need here.
            for (ActivityManager.RunningServiceInfo info :
                    manager.getRunningServices(Integer.MAX_VALUE)) {
                if (info.service != null && SocksVpnService.class.getName()
                        .equals(info.service.getClassName())) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /** Whether this app currently owns an active VPN network. */
    public static boolean hasActiveVpnNetwork(Context context) {
        ConnectivityManager manager = (ConnectivityManager)
                context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }
        try {
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
                if (capabilities == null || !capabilities.hasTransport(
                        NetworkCapabilities.TRANSPORT_VPN)) {
                    continue;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    TransportInfo info = capabilities.getTransportInfo();
                    if (info instanceof VpnTransportInfo) {
                        String owner = ((VpnTransportInfo) info).getOwnerPackageName();
                        if (context.getPackageName().equals(owner)) {
                            return true;
                        }
                        continue;
                    }
                }
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public static boolean isVpnRunning(Context context) {
        if (!runningFlagFile(context).exists()) {
            return false;
        }
        // Some OEMs (notably vivo/OriginOS) kill both app processes when
        // the task is swiped away from Recents, without calling
        // onDestroy()/onRevoke(). The flag file then survives even though
        // the VPN is gone, leaving the tile stuck on. Reconcile the flag
        // against the actual service / VPN network and clear it if stale.
        if (isVpnServiceAlive(context) || hasActiveVpnNetwork(context)) {
            return true;
        }
        setVpnRunning(context, false);
        return false;
    }

    public static int exec(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(cmd);

            return p.waitFor();
        } catch (Exception e) {
            return -1;
        }
    }

    public static void killPidFile(String f) {
        File file = new File(f);

        if (!file.exists()) {
            return;
        }

        InputStream i;
        try {
            i = new FileInputStream(file);
        } catch (Exception e) {
            return;
        }

        byte[] buf = new byte[512];
        int len;
        StringBuilder str = new StringBuilder();

        try {
            while ((len = i.read(buf, 0, 512)) > 0) {
                str.append(new String(buf, 0, len));
            }
            i.close();
        } catch (Exception e) {
            return;
        }

        try {
            int pid = Integer.parseInt(str.toString().trim().replace("\n", ""));
            Runtime.getRuntime().exec("kill " + pid).waitFor();
            if(!file.delete())
                Log.w(TAG, "failed to delete pidfile");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static String join(List<String> list, String separator) {
        if (list.isEmpty()) return "";

        StringBuilder ret = new StringBuilder();

        for (String s : list) {
            ret.append(s).append(separator);
        }

        return ret.substring(0, ret.length() - separator.length());
    }

    public static void makePdnsdConf(Context context, String dns, int port) {
        String conf = context.getString(R.string.pdnsd_conf)
                .replace("{DIR}", context.getFilesDir().toString())
                .replace("{IP}", dns)
                .replace("{PORT}", Integer.toString(port));

        File f = new File(context.getFilesDir() + "/pdnsd.conf");

        if (f.exists()) {
            if(!f.delete())
                Log.w(TAG, "failed to delete pdnsd.conf");
        }

        try {
            OutputStream out = new FileOutputStream(f);
            out.write(conf.getBytes());
            out.flush();
            out.close();
        } catch (Exception e) {
            e.printStackTrace();
        }

        File cache = new File(context.getFilesDir() + "/pdnsd.cache");

        if (!cache.exists()) {
            try {
                if(!cache.createNewFile())
                    Log.w(TAG, "failed to create pdnsd.cache");
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    public static void startVpn(Context context, Profile profile) {
        Intent i = new Intent(context, SocksVpnService.class)
                .putExtra(INTENT_NAME, profile.getName())
                .putExtra(INTENT_SERVER, profile.getServer())
                .putExtra(INTENT_PORT, profile.getPort())
                .putExtra(INTENT_ROUTE, profile.getRoute())
                .putExtra(INTENT_DNS, profile.getDns())
                .putExtra(INTENT_DNS_PORT, profile.getDnsPort())
                .putExtra(INTENT_PER_APP, profile.isPerApp())
                .putExtra(INTENT_IPV6_PROXY, profile.hasIPv6());

        if (profile.isUserPw()) {
            i.putExtra(INTENT_USERNAME, profile.getUsername())
                    .putExtra(INTENT_PASSWORD, profile.getPassword());
        }

        if (profile.isPerApp()) {
            i.putExtra(INTENT_APP_BYPASS, profile.isBypassApp())
                    .putExtra(INTENT_APP_LIST, profile.getAppList().split("\n"));
        }

        if (profile.hasUDP()) {
            i.putExtra(INTENT_UDP_GW, profile.getUDPGW());
        }

        // The service calls startForeground() as soon as it starts, so it
        // must be started as a foreground service on Android 8.0+. This
        // also allows starting it from the Quick Settings tile while the
        // app itself is in the background.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(i);
        } else {
            context.startService(i);
        }

        requestTileUpdate(context);
    }

    /** Send an explicit stop command to the VPN service. */
    public static void stopVpn(Context context) {
        Intent i = new Intent(context, SocksVpnService.class)
                .setAction(SocksVpnService.ACTION_STOP);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(i);
        } else {
            context.startService(i);
        }
        setVpnRunning(context, false);
        requestTileUpdate(context);
    }

    /** Ask the system to refresh the Quick Settings tile state. */
    public static void requestTileUpdate(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                TileService.requestListeningState(context,
                        new ComponentName(context, "net.typeblog.socks.SocksTileService"));
            } catch (Exception ignored) {
            }
        }
    }
}
