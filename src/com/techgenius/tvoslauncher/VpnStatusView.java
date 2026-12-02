package com.techgenius.tvoslauncher;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;

/** Passive VPN indicator: observes Android networks without starting or changing a VPN. */
final class VpnStatusView extends ImageView {
    private final ConnectivityManager connectivity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::refreshStatus;
    private ConnectivityManager.NetworkCallback callback;
    private int displayedState = -2;

    VpnStatusView(Context context) {
        super(context);
        connectivity = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        setScaleType(ScaleType.CENTER);
        setFocusable(false);
        setClickable(false);
        render(-1);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getWindowVisibility() == View.VISIBLE) startWatching();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (main == null || !isAttachedToWindow()) return;
        if (visibility == View.VISIBLE) startWatching();
        else stopWatching();
    }

    @Override protected void onDetachedFromWindow() {
        stopWatching();
        super.onDetachedFromWindow();
    }

    private void startWatching() {
        if (callback != null || connectivity == null) return;
        ConnectivityManager.NetworkCallback watcher = new ConnectivityManager.NetworkCallback() {
            private void changed() {
                // Query outside the callback: onAvailable can precede capability delivery.
                main.removeCallbacks(refresh);
                main.post(refresh);
            }
            @Override public void onAvailable(Network network) { changed(); }
            @Override public void onLost(Network network) { changed(); }
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) { changed(); }
        };
        try {
            // NOT_VPN is included by default; remove it so VPN transports can match.
            NetworkRequest request = new NetworkRequest.Builder()
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN).build();
            connectivity.registerNetworkCallback(request, watcher);
            callback = watcher;
            refreshStatus();
        } catch (RuntimeException e) {
            render(-1);
        }
    }

    private void stopWatching() {
        ConnectivityManager.NetworkCallback old = callback;
        callback = null;
        if (old != null) {
            try { connectivity.unregisterNetworkCallback(old); }
            catch (RuntimeException ignored) { }
        }
        main.removeCallbacks(refresh);
    }

    private void refreshStatus() {
        if (callback == null) return;
        try {
            boolean active = false;
            for (Network network : connectivity.getAllNetworks()) {
                NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    active = true;
                    break;
                }
            }
            render(active ? 1 : 0);
        } catch (RuntimeException e) {
            render(-1);
        }
    }

    private void render(int state) {
        if (displayedState == state) return;
        displayedState = state;
        int label = state == 1 ? R.string.vpn_status_on
                : state == 0 ? R.string.vpn_status_off : R.string.vpn_status_unknown;
        String description = I18n.resourceString(getContext(), label);
        int color = state == 1 ? 0xFF30D158 : state == 0 ? 0xFF9A9DA6 : 0xFFFFC46B;
        setImageBitmap(Glyphs.get("shield", Ui.px(getContext(), 21), color));
        setContentDescription(description);
    }
}
