package com.islandblock.superisland;

import android.content.Context;

import com.astraisland.sdk.EndReason;
import com.astraisland.sdk.IslandActivity;
import com.astraisland.sdk.IslandCallback;
import com.astraisland.sdk.IslandClient;
import com.astraisland.sdk.IslandResult;

import java.util.List;

/** 兼容旧版：把岛内容继续交给星流显示。 */
final class StarIslandHost implements IslandHost {
    private final IslandClient client;
    private Callback callback;

    StarIslandHost(Context context) {
        client = new IslandClient(context);
    }

    @Override
    public void setCallback(final Callback callback) {
        this.callback = callback;
        client.setCallback(new IslandCallback() {
            @Override
            public void onStateChanged(IslandClient.State state) {
                if (callback != null) {
                    callback.onStateChanged(state == IslandClient.State.READY);
                }
            }

            @Override
            public void onAction(String activityId, String actionId) {
                if (callback != null) callback.onAction(activityId, actionId);
            }

            @Override
            public void onEnded(String activityId, EndReason reason) {
                if (callback != null) callback.onEnded(activityId, reason);
            }

            @Override
            public void onDismissed(String activityId) {
                if (callback != null) callback.onDismissed(activityId);
            }

            @Override
            public void onExpanded(String activityId) {
                if (callback != null) callback.onExpanded(activityId);
            }

            @Override
            public void onCollapsed(String activityId) {
                if (callback != null) callback.onCollapsed(activityId);
            }
        });
    }

    @Override
    public void connect() {
        client.connect();
    }

    @Override
    public void disconnect() {
        client.disconnect();
    }

    @Override
    public boolean isHostInstalled() {
        return client.isHostInstalled();
    }

    @Override
    public IslandResult start(IslandActivity activity, int rank) {
        return client.start(activity);
    }

    @Override
    public IslandResult update(IslandActivity activity, int rank) {
        return client.update(activity);
    }

    @Override
    public IslandResult end(String id) {
        return client.end(id);
    }

    @Override
    public List<String> listMine() {
        return client.listMine();
    }
}
