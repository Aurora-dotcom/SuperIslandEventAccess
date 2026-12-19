package com.islandblock.superisland;

import com.astraisland.sdk.EndReason;
import com.astraisland.sdk.IslandActivity;
import com.astraisland.sdk.IslandResult;

import java.util.List;

/**
 * 岛显示宿主的统一接口；当前由星流 SDK 宿主实现。
 */
interface IslandHost {
    interface Callback {
        void onStateChanged(boolean ready);
        void onAction(String activityId, String actionId);
        void onEnded(String activityId, EndReason reason);
        void onDismissed(String activityId);
        void onExpanded(String activityId);
        void onCollapsed(String activityId);
    }

    void setCallback(Callback callback);

    void connect();

    void disconnect();

    boolean isHostInstalled();

    IslandResult start(IslandActivity activity, int rank);

    IslandResult update(IslandActivity activity, int rank);

    IslandResult end(String id);

    List<String> listMine();
}
