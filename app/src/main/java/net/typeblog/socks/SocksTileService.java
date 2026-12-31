package net.typeblog.socks;

import android.annotation.TargetApi;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.drawable.Icon;
import android.net.VpnService;
import android.os.Build;
import android.os.IBinder;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.text.TextUtils;

import net.typeblog.socks.util.Profile;
import net.typeblog.socks.util.ProfileManager;
import net.typeblog.socks.util.Utility;

/**
 * Quick Settings tile (shown in the control centre on vivo / OriginOS and
 * other Android 7.0+ devices). Tapping the tile toggles the SOCKS5 proxy
 * using the default profile, without opening the app.
 */
@TargetApi(Build.VERSION_CODES.N)
public class SocksTileService extends TileService {
    public static final String EXTRA_TOGGLE_VPN = "net.typeblog.socks.TOGGLE_VPN";

    private IVpnService mBinder;
    private boolean mBound = false;

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            mBinder = IVpnService.Stub.asInterface(binder);
            updateTile();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            // The VPN process died (e.g. the task was swiped away and
            // the OEM killed the app), so the VPN is definitely off.
            mBinder = null;
            Utility.setVpnRunning(SocksTileService.this, false);
            updateTile(false);
        }
    };

    @Override
    public void onStartListening() {
        super.onStartListening();
        // Bind (without auto-creating) so we can ask the VPN service
        // whether it is currently running.
        if (!mBound) {
            mBound = bindService(new Intent(this, SocksVpnService.class), mConnection, 0);
            if (!mBound) {
                // Binding without BIND_AUTO_CREATE only succeeds when
                // the VPN service is actually running. Failure means
                // the process is gone (e.g. swiped away and killed by
                // the OEM), so clear any stale running flag at once.
                Utility.setVpnRunning(this, false);
                updateTile(false);
                return;
            }
        }
        updateTile();
    }

    @Override
    public void onStopListening() {
        super.onStopListening();
        if (mBound) {
            try {
                unbindService(mConnection);
            } catch (Exception ignored) {
            }
            mBound = false;
            mBinder = null;
        }
    }

    @Override
    public void onClick() {
        super.onClick();

        if (isRunning()) {
            // Stop through the binder when it is connected, and also
            // stopService() as a fallback: binding is asynchronous, so
            // on a quick second tap the binder may not be ready yet,
            // which previously made the tile unable to turn off.
            if (mBinder != null) {
                try {
                    mBinder.stop();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
            Utility.stopVpn(this);
            updateTile(false);
            return;
        }

        Profile profile = new ProfileManager(getApplicationContext()).getDefault();

        // No server configured yet, or the system still needs the user to
        // grant VPN permission: hand over to the main UI, which runs the
        // permission flow and then starts the proxy.
        if (profile == null || TextUtils.isEmpty(profile.getServer())
                || VpnService.prepare(this) != null) {
            Intent intent = new Intent(this, MainActivity.class)
                    .putExtra(EXTRA_TOGGLE_VPN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivityAndCollapse(intent);
            return;
        }

        Utility.startVpn(this, profile);
        updateTile(true);
    }

    private boolean isRunning() {
        // A connected binder is authoritative. Otherwise fall back to
        // the flag file, which Utility reconciles against the actual
        // VPN service/network so a stale flag cannot stick the tile on
        // after the app process has been killed.
        if (mBinder != null) {
            try {
                boolean running = mBinder.isRunning();
                Utility.setVpnRunning(this, running);
                return running;
            } catch (Exception e) {
                mBinder = null;
            }
        }
        return Utility.isVpnRunning(this);
    }

    private void updateTile() {
        updateTile(isRunning());
    }

    private void updateTile(boolean running) {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        tile.setState(running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(getString(R.string.tile_label));
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_vpn));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.setSubtitle(getString(running ? R.string.tile_on : R.string.tile_off));
        }
        tile.updateTile();
    }
}
