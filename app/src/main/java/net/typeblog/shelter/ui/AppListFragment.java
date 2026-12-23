package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.RemoteException;
import android.view.ContextMenu;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.ActionMode;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.IAppInstallCallback;
import net.typeblog.shelter.services.IGetAppsCallback;
import net.typeblog.shelter.services.ILoadIconCallback;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ShelterService;
import net.typeblog.shelter.util.ApplicationInfoWrapper;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.ShizukuHelper;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class AppListFragment extends BaseFragment {
    static final String BROADCAST_REFRESH = "net.typeblog.shelter.broadcast.REFRESH";

    // Menu Items
    private static final int MENU_ITEM_CLONE = 10001;
    private static final int MENU_ITEM_UNINSTALL = 10002;
    private static final int MENU_ITEM_FREEZE = 10003;
    private static final int MENU_ITEM_UNFREEZE = 10004;
    private static final int MENU_ITEM_LAUNCH = 10005;
    private static final int MENU_ITEM_CREATE_UNFREEZE_SHORTCUT = 10006;
    private static final int MENU_ITEM_AUTO_FREEZE = 10007;
    private static final int MENU_ITEM_ALLOW_CROSS_PROFILE_WIDGET = 10008;
    private static final int MENU_ITEM_ALLOW_CROSS_PROFILE_INTERACTION = 10009;
    private static final int MENU_ITEM_MANAGE = 10010;
    private static final int MENU_ITEM_SUSPEND = 10011;
    private static final int MENU_ITEM_UNSUSPEND = 10012;
    private static final int MENU_ITEM_MOVE_TO_WORK = 10013;
    private static final int MENU_ITEM_GROUPS = 10014;
    private static final int MENU_ITEM_TIMED_UNFREEZE = 10015;
    private static final int MENU_ITEM_PERSONAL_FREEZE = 10016;
    private static final int MENU_ITEM_PERSONAL_UNFREEZE = 10017;

    // Items of the multi-select bar
    private static final int MENU_BATCH_SELECT_ALL = 10101;
    private static final int MENU_BATCH_FREEZE = 10102;
    private static final int MENU_BATCH_UNFREEZE = 10103;
    private static final int MENU_BATCH_SUSPEND = 10104;
    private static final int MENU_BATCH_UNSUSPEND = 10105;
    private static final int MENU_BATCH_ADD_TO_GROUP = 10106;
    private static final int MENU_BATCH_CLONE = 10107;
    private static final int MENU_BATCH_UNINSTALL = 10108;
    private static final int MENU_BATCH_AUTO_FREEZE = 10109;
    private static final int MENU_BATCH_SHORTCUTS = 10110;

    static final String PREF_SORT = "app_list_sort";
    static final String PREF_FILTER = "app_list_filter";
    static final String PREF_NEXT_STEPS = "next_steps_after_clone";

    private IShelterService mService = null;
    private boolean mIsRemote = false;
    private boolean mRefreshing = false;
    private Drawable mDefaultIcon = null;
    private ApplicationInfoWrapper mSelectedApp = null;

    // Apps waiting to be cloned or uninstalled one after the other (multi-select)
    private final java.util.ArrayDeque<ApplicationInfoWrapper> mQueue = new java.util.ArrayDeque<>();
    private boolean mQueueIsInstall = false;
    // "Move to work profile": the personal copy is removed once this package has been cloned
    private String mMovePending = null;

    // Cache of allowed Cross-profile widget providers
    // Only useful if this fragment manages the work profile
    private Set<String> mCrossProfileWidgetProviders = new HashSet<>();

    // Packages allowed to interact across profiles
    private Set<String> mCrossProfilePackages = new HashSet<>();

    // Views
    private RecyclerView mList = null;
    private AppListAdapter mAdapter = null;
    private boolean mLoadedOnce = false;
    private SwipeRefreshLayout mSwipeRefresh = null;

    // Variable to store the current action mode object if any
    private ActionMode mActionMode = null;

    // Receiver for Refresh events
    // used for app changes
    private BroadcastReceiver mRefreshReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    // Receiver for context menu closed event
    private BroadcastReceiver mContextMenuClosedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            mSelectedApp = null;
        }
    };

    // Receiver for search event
    private BroadcastReceiver mSearchReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String query = intent.getStringExtra("text");
            if ("".equals(query)) {
                // Consider empty query as null
                query = null;
            }
            mAdapter.setSearchQuery(query);
            // Shelter Plus: how many matches each tab has, shown on the tabs
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).setSearchCount(mIsRemote, query == null ? -1 : mAdapter.getItemCount());
            }
        }
    };

    static AppListFragment newInstance(boolean isRemote) {
        AppListFragment fragment = new AppListFragment();
        Bundle args = new Bundle();
        // Note: the service is taken from the activity instead of being passed in here.
        // Arguments outlive the process, a Binder to a service does not.
        args.putBoolean("is_remote", isRemote);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mDefaultIcon = getActivity().getPackageManager().getDefaultActivityIcon();
        mIsRemote = getArguments().getBoolean("is_remote");
        mService = ((MainActivity) getActivity()).getService(mIsRemote);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mIsRemote) net.typeblog.shelter.util.ShortcutKeeper.onResume(getContext());
        LocalBroadcastManager.getInstance(getContext())
                .registerReceiver(mRefreshReceiver, new IntentFilter(BROADCAST_REFRESH));
        LocalBroadcastManager.getInstance(getContext())
                .registerReceiver(mContextMenuClosedReceiver,
                        new IntentFilter(MainActivity.BROADCAST_CONTEXT_MENU_CLOSED));
        refresh();
    }

    // Searching applies to both tabs, also the one that is not on screen (it is started but not
    // resumed), so that each tab can show how many apps match
    @Override
    public void onStart() {
        super.onStart();
        LocalBroadcastManager.getInstance(getContext())
                .registerReceiver(mSearchReceiver,
                        new IntentFilter(MainActivity.BROADCAST_SEARCH_FILTER_CHANGED));
        // Loaded beside the visible tab (not yet resumed): fetch its list now, so a search can
        // count its matches and switching to it is instant
        if (!mLoadedOnce && !mRefreshing) refresh();
        // A search that started before this tab existed
        if (mAdapter != null && getActivity() instanceof MainActivity && !((MainActivity) getActivity()).mSearchQuery.isEmpty()) {
            mAdapter.setSearchQuery(((MainActivity) getActivity()).mSearchQuery);
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        LocalBroadcastManager.getInstance(getContext())
                .unregisterReceiver(mSearchReceiver);
    }

    @Override
    public void onPause() {
        super.onPause();
        if (mIsRemote) net.typeblog.shelter.util.ShortcutKeeper.onPause();
        mSelectedApp = null;
        LocalBroadcastManager.getInstance(getContext())
                .unregisterReceiver(mRefreshReceiver);
        LocalBroadcastManager.getInstance(getContext())
                .unregisterReceiver(mContextMenuClosedReceiver);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_list, container, false);

        // Save the views
        mList = view.findViewById(R.id.fragment_list_recycler_view);
        mSwipeRefresh = view.findViewById(R.id.fragment_swipe_refresh);
        mAdapter = new AppListAdapter(mService, mDefaultIcon);
        mAdapter.setContextMenuHandler((info, v) -> {
            mSelectedApp = info;
            mList.showContextMenuForChild(v);
        });
        // Long-press selects several apps: to freeze, pause, group or uninstall them in the
        // work profile, and to clone several at once from either list
        mAdapter.allowMultiSelect();
        mAdapter.setActionModeHandler(this::createMultiSelectActionMode);
        mAdapter.setActionModeCancelHandler(() -> {
            if (mActionMode != null) {
                mActionMode.finish();
            }
        });
        applySortAndFilter();
        mAdapter.setStyle(mIsRemote, ListStyle.grid(), ListStyle.compact(), ListStyle.simple());
        mList.setAdapter(mAdapter);
        applyLayoutManager(getResources().getConfiguration().screenWidthDp);
        mList.setHasFixedSize(true);
        // Room for the floating tab bar: the list scrolls on underneath it
        mList.setClipToPadding(false);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(mList, (v, insets) -> {
            int bottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom;
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), bottom + ListStyle.dp(v.getContext(), 100));
            return insets;
        });
        setupBanner(view);
        setupSwipe();

        mSwipeRefresh.setOnRefreshListener(this::refresh);
        registerForContextMenu(mList);

        return view;
    }

    // ---- Shelter Plus: banner, swipe, friction, the egg ----

    private void setupBanner(View view) {
        View banner = view.findViewById(R.id.list_banner);
        String pref = mIsRemote ? ListStyle.PREF_BANNER_WORK : ListStyle.PREF_BANNER_MAIN;
        if (LocalStorageManager.getInstance().getBoolean(pref, false)) return;
        int colorRes = mIsRemote ? R.color.cat_work : R.color.cat_files;
        int color = androidx.core.content.ContextCompat.getColor(requireContext(), colorRes);
        banner.setBackgroundTintList(android.content.res.ColorStateList.valueOf(HubFragment.tint(requireContext(), color, 0.16f)));
        android.widget.ImageView icon = view.findViewById(R.id.list_banner_icon);
        icon.setImageResource(mIsRemote ? R.drawable.ic_p_work : R.drawable.ic_p_home);
        // A lighter shade at night, so the symbol stands out on the dark card
        icon.setImageTintList(android.content.res.ColorStateList.valueOf(
                WorkSettingsFragments.Base.symbolColor(requireContext(), colorRes)));
        ((android.widget.TextView) view.findViewById(R.id.list_banner_text)).setText(mIsRemote
                ? (ListStyle.swipe() && !ListStyle.grid() ? R.string.list_banner_work_swipe : R.string.list_banner_work)
                : R.string.list_banner_main);
        banner.setVisibility(View.VISIBLE);
        view.findViewById(R.id.list_banner_ok).setOnClickListener(v -> {
            LocalStorageManager.getInstance().setBoolean(pref, true);
            banner.setVisibility(View.GONE);
        });
    }

    private void setupSwipe() {
        if (!ListStyle.swipe() || ListStyle.grid()) return;
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final int freezeColor = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.cat_files);
        final int openColor = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.cat_dual);
        new androidx.recyclerview.widget.ItemTouchHelper(new androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(0,
                androidx.recyclerview.widget.ItemTouchHelper.LEFT | androidx.recyclerview.widget.ItemTouchHelper.RIGHT) {
            @Override
            public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh, @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public int getSwipeDirs(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
                if (mAdapter.isMultiSelectMode()) return 0;
                // Freezing personal apps needs Shizuku; opening works everywhere
                return mIsRemote || ShizukuHelper.isAvailable() ? super.getSwipeDirs(rv, vh)
                        : androidx.recyclerview.widget.ItemTouchHelper.RIGHT;
            }

            @Override
            public void onChildDraw(@NonNull android.graphics.Canvas c, @NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh,
                                    float dX, float dY, int actionState, boolean active) {
                View item = vh.itemView;
                if (dX != 0) {
                    ApplicationInfoWrapper app = mAdapter.getItem(vh.getAdapterPosition());
                    boolean open = dX > 0;
                    paint.setColor(open ? openColor : freezeColor);
                    float left = open ? item.getLeft() : item.getRight() + dX;
                    float right = open ? item.getLeft() + dX : item.getRight();
                    c.drawRect(left, item.getTop(), right, item.getBottom(), paint);
                    paint.setColor(0xFFFFFFFF);
                    paint.setTextSize(ListStyle.dp(rv.getContext(), 15));
                    String label = getString(open ? R.string.swipe_open
                            : (app != null && (app.isHidden() || !app.getEnabled()) ? R.string.swipe_unfreeze : R.string.swipe_freeze));
                    float tw = paint.measureText(label);
                    float x = open ? item.getLeft() + ListStyle.dp(rv.getContext(), 24) : item.getRight() - ListStyle.dp(rv.getContext(), 24) - tw;
                    c.drawText(label, x, item.getTop() + item.getHeight() / 2f + paint.getTextSize() / 3, paint);
                }
                super.onChildDraw(c, rv, vh, dX, dY, actionState, active);
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int direction) {
                int pos = vh.getAdapterPosition();
                ApplicationInfoWrapper app = mAdapter.getItem(pos);
                mAdapter.notifyItemChanged(pos);
                if (app == null) return;
                ListStyle.feedback(mList);
                if (direction == androidx.recyclerview.widget.ItemTouchHelper.RIGHT) {
                    openApp(app);
                } else {
                    toggleFrozen(app);
                }
            }
        }).attachToRecyclerView(mList);
    }

    private void openApp(ApplicationInfoWrapper app) {
        if (mIsRemote) {
            Runnable go = () -> {
                Intent intent = new Intent(DummyActivity.UNFREEZE_AND_LAUNCH);
                intent.setComponent(new ComponentName(getContext(), DummyActivity.class));
                intent.putExtra("packageName", app.getPackageName());
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                DummyActivity.registerSameProcessRequest(intent);
                startActivity(intent);
            };
            if (app.isHidden()) withFriction(app, go);
            else go.run();
        } else {
            Intent launch = requireContext().getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            if (launch == null) {
                Toast.makeText(getContext(), R.string.swipe_cannot_open, Toast.LENGTH_SHORT).show();
                return;
            }
            startActivity(launch);
        }
    }

    private void toggleFrozen(ApplicationInfoWrapper app) {
        if (!mIsRemote) {
            setPersonalAppEnabled(app, !app.getEnabled());
            return;
        }
        if (app.isHidden()) {
            withFriction(app, () -> {
                try {
                    mService.unfreezeApp(app);
                } catch (RemoteException e) {
                    // Refreshed below either way
                }
                Toast.makeText(getContext(), getString(R.string.unfreeze_success, app.getLabel()), Toast.LENGTH_SHORT).show();
                Egg.hatch(getActivity());
                refresh();
            });
        } else {
            try {
                mService.freezeApp(app);
            } catch (RemoteException e) {
                // Refreshed below either way
            }
            Toast.makeText(getContext(), getString(R.string.freeze_success, app.getLabel()), Toast.LENGTH_SHORT).show();
            refresh();
        }
    }

    // "Unfreeze with friction": some apps make you wait ten seconds first
    private void withFriction(ApplicationInfoWrapper app, Runnable go) {
        boolean slow = false;
        if (mIsRemote) {
            try {
                Bundle f = mService.call(net.typeblog.shelter.plus.PlusCommands.F_GET, new Bundle());
                String[] friction = f == null ? null : f.getStringArray("friction");
                if (friction != null) for (String p : friction) if (p.equals(app.getPackageName())) slow = true;
            } catch (RemoteException | RuntimeException e) {
                // No friction then
            }
        }
        if (!slow) {
            go.run();
            return;
        }
        final int[] left = {10};
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.friction_title, app.getLabel()))
                .setMessage(getString(R.string.friction_wait, left[0]))
                .setPositiveButton(R.string.friction_go, (d, w) -> go.run())
                .setNegativeButton(R.string.friction_skip, null)
                .create();
        dialog.show();
        android.widget.Button yes = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        yes.setEnabled(false);
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                // The page may have gone (turned screen) while the dialog was counting
                if (!isAdded() || !dialog.isShowing()) return;
                left[0]--;
                if (left[0] <= 0) {
                    dialog.setMessage(getString(R.string.friction_ready));
                    yes.setEnabled(true);
                } else {
                    dialog.setMessage(getString(R.string.friction_wait, left[0]));
                    mFrictionHandler.postDelayed(this, 1000);
                }
            }
        };
        dialog.setOnDismissListener(d -> {
            mFrictionHandler.removeCallbacks(tick);
            if (mFrictionDialog == dialog) mFrictionDialog = null;
        });
        mFrictionDialog = dialog;
        mFrictionHandler.post(tick);
    }

    private final android.os.Handler mFrictionHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private AlertDialog mFrictionDialog = null;

    @Override
    public void onDestroyView() {
        // A countdown must not outlive the page it belongs to
        mFrictionHandler.removeCallbacksAndMessages(null);
        if (mFrictionDialog != null) {
            try {
                mFrictionDialog.dismiss();
            } catch (RuntimeException e) {
                // Its window is gone already
            }
            mFrictionDialog = null;
        }
        super.onDestroyView();
    }

    void refresh() {
        if (mAdapter == null || mService == null) return;
        if (mRefreshing) return;
        if (mAdapter.isMultiSelectMode()) {
            mSwipeRefresh.setRefreshing(false);
            return; // Disallow refreshing when we are multi-selecting
        }
        mRefreshing = true;
        mSwipeRefresh.setRefreshing(true);

        try {
            mService.getApps(new IGetAppsCallback.Stub() {
                @Override
                public void callback(List<ApplicationInfoWrapper> apps) {
                    if (mIsRemote) {
                        mCrossProfileWidgetProviders.clear();
                        mCrossProfilePackages.clear();

                        // Update the cross-profile packages / widget providers list
                        // These are extras; a failure here must never keep the list from showing up
                        try {
                            mCrossProfileWidgetProviders.addAll(mService.getCrossProfileWidgetProviders());
                        } catch (RemoteException | RuntimeException e) {
                            DebugLog.e("Could not query cross-profile widget providers", e);
                        }

                        try {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                                mCrossProfilePackages.addAll(mService.getCrossProfilePackages());
                        } catch (RemoteException | RuntimeException e) {
                            DebugLog.e("Could not query cross-profile packages", e);
                        }

                        try {
                            Utility.deleteMissingApps(
                                    LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE,
                                    apps);
                        } catch (RuntimeException e) {
                            DebugLog.e("Could not clean up the auto freeze list", e);
                        }
                        syncAutoFreezeList();
                        updateWidgetData(apps);
                    }

                    runOnUiThread(() -> {
                        mSwipeRefresh.setRefreshing(false);
                        applySortAndFilter();
                        mAdapter.setData(apps);
                        mRefreshing = false;
                        mLoadedOnce = true;
                        // Shelter Plus: the match count of a search, now that the list is here
                        if (mAdapter != null && getActivity() instanceof MainActivity && !((MainActivity) getActivity()).mSearchQuery.isEmpty()) {
                            ((MainActivity) getActivity()).setSearchCount(mIsRemote, mAdapter.getItemCount());
                        }
                    });
                }
            }, ((MainActivity) getActivity()).mShowAll);
        } catch (RemoteException | RuntimeException e) {
            DebugLog.e("Could not request the app list (remote=" + mIsRemote + ")", e);
            mRefreshing = false;
            mSwipeRefresh.setRefreshing(false);
        }
    }

    // Showing or hiding the selection bar makes the system lay the screen out again, and a list
    // that is scrolled to its end comes back somewhere else: the next tap would then hit a
    // different app than the one under the finger. Remember where the list is and put it back
    // once the bar has changed.
    private void pinListPosition() {
        if (mList == null) return;
        final LinearLayoutManager layoutManager = (LinearLayoutManager) mList.getLayoutManager();
        if (layoutManager == null) return;
        final int firstPosition = layoutManager.findFirstVisibleItemPosition();
        final View firstView = layoutManager.findViewByPosition(firstPosition);
        if (firstPosition == RecyclerView.NO_POSITION || firstView == null) return;
        final int firstOffset = firstView.getTop() - mList.getPaddingTop();
        final Runnable restore = () -> {
            if (mList == null) return;
            // Scrolling by the difference takes effect at once; asking for a position does
            // not, because the layout request it relies on gets lost at this moment
            View view = layoutManager.findViewByPosition(firstPosition);
            if (view != null) {
                int delta = (view.getTop() - mList.getPaddingTop()) - firstOffset;
                if (delta != 0) mList.scrollBy(0, delta);
            } else {
                layoutManager.scrollToPositionWithOffset(firstPosition, firstOffset);
            }
        };
        mList.post(restore);
        mList.postDelayed(restore, 120);
        mList.postDelayed(restore, 350);
    }

    // Enter multi-select mode for work profile
    boolean createMultiSelectActionMode() {
        pinListPosition();

        mActionMode = ((AppCompatActivity) getActivity()).startSupportActionMode(new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                menu.add(Menu.NONE, MENU_BATCH_SELECT_ALL, Menu.NONE, R.string.batch_select_all)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                if (mIsRemote) {
                    menu.add(Menu.NONE, MENU_BATCH_FREEZE, Menu.NONE, R.string.batch_freeze)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                    menu.add(Menu.NONE, MENU_BATCH_UNFREEZE, Menu.NONE, R.string.batch_unfreeze)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                    menu.add(Menu.NONE, MENU_BATCH_SUSPEND, Menu.NONE, R.string.batch_suspend)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                    menu.add(Menu.NONE, MENU_BATCH_UNSUSPEND, Menu.NONE, R.string.batch_unsuspend)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                    menu.add(Menu.NONE, MENU_BATCH_ADD_TO_GROUP, Menu.NONE, R.string.batch_add_to_group)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                    menu.add(Menu.NONE, MENU_BATCH_AUTO_FREEZE, Menu.NONE, R.string.batch_auto_freeze)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                    menu.add(Menu.NONE, MENU_ITEM_CREATE_UNFREEZE_SHORTCUT, Menu.NONE, R.string.create_unfreeze_shortcut)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                    menu.add(Menu.NONE, MENU_BATCH_SHORTCUTS, Menu.NONE, R.string.batch_shortcuts)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                }
                menu.add(Menu.NONE, MENU_BATCH_CLONE, Menu.NONE,
                                mIsRemote ? R.string.clone_to_main_profile : R.string.clone_to_work_profile)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                menu.add(Menu.NONE, MENU_BATCH_UNINSTALL, Menu.NONE, R.string.uninstall_app)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                mode.setTitle(R.string.batch_operation);
                return true;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                if (item.getItemId() == MENU_BATCH_SELECT_ALL) {
                    mAdapter.selectAll();
                    return true;
                }

                List<ApplicationInfoWrapper> list = mAdapter.getSelectedItems();
                if (list == null) {
                    // We can't perform any action on nothing
                    return false;
                }

                switch (item.getItemId()) {
                    case MENU_BATCH_SHORTCUTS:
                        addShortcutPerApp(new ArrayList<>(list));
                        mode.finish();
                        return true;
                    case MENU_ITEM_CREATE_UNFREEZE_SHORTCUT:
                        // When multiple apps are selected for creating unfreeze & launch shortcut
                        // the shortcut will launch the first one, before which all the others
                        // will be unfrozen. This helps apps that has dependency relationships.
                        loadIconAndAddUnfreezeShortcut(list.get(0), list);
                        mode.finish();
                        return true;
                    case MENU_BATCH_FREEZE:
                    case MENU_BATCH_UNFREEZE:
                        mode.finish();
                        batchSetFrozen(list, item.getItemId() == MENU_BATCH_FREEZE);
                        return true;
                    case MENU_BATCH_SUSPEND:
                    case MENU_BATCH_UNSUSPEND:
                        mode.finish();
                        batchSetSuspended(list, item.getItemId() == MENU_BATCH_SUSPEND);
                        return true;
                    case MENU_BATCH_ADD_TO_GROUP:
                        mode.finish();
                        showAddToGroupDialog(list);
                        return true;
                    case MENU_BATCH_AUTO_FREEZE:
                        mode.finish();
                        for (ApplicationInfoWrapper app : list) {
                            if (!LocalStorageManager.getInstance().stringListContains(
                                    LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, app.getPackageName())) {
                                LocalStorageManager.getInstance().appendStringList(
                                        LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, app.getPackageName());
                            }
                        }
                        syncAutoFreezeList();
                        Toast.makeText(getContext(), getResources().getQuantityString(
                                R.plurals.batch_auto_freeze_done, list.size(), list.size()), Toast.LENGTH_SHORT).show();
                        return true;
                    case MENU_BATCH_CLONE:
                    case MENU_BATCH_UNINSTALL: {
                        boolean isInstall = item.getItemId() == MENU_BATCH_CLONE;
                        // System apps cannot be removed, and are switched on rather than cloned
                        List<ApplicationInfoWrapper> usable = list.stream()
                                .filter((app) -> isInstall ? (mIsRemote ? !app.isSystem() : true) : !app.isSystem())
                                .collect(Collectors.toList());
                        mode.finish();
                        if (usable.isEmpty()) {
                            Toast.makeText(getContext(), R.string.batch_nothing_to_do, Toast.LENGTH_SHORT).show();
                        } else if (isInstall && !mIsRemote) {
                            // Into the work profile: "Do you need a clone?" first, once for all
                            cloneToWorkAfterAdvice(usable, () -> startQueue(usable, true));
                        } else {
                            startQueue(usable, isInstall);
                        }
                        return true;
                    }
                }

                return false;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
                pinListPosition();
                mActionMode = null;
                mAdapter.cancelMultiSelectMode();
            }
        });
        return true;
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {
        super.onCreateContextMenu(menu, v, menuInfo);
        if (mSelectedApp == null) return;

        if (mIsRemote) {
            if (!mSelectedApp.isSystem())
                menu.add(Menu.NONE, MENU_ITEM_CLONE, Menu.NONE, R.string.clone_to_main_profile);
            // Freezing / Unfreezing is only available in profiles that we can control
            if (mSelectedApp.isHidden()) {
                menu.add(Menu.NONE, MENU_ITEM_UNFREEZE, Menu.NONE, R.string.unfreeze_app);
                menu.add(Menu.NONE, MENU_ITEM_TIMED_UNFREEZE, Menu.NONE, R.string.timed_unfreeze);
                menu.add(Menu.NONE, MENU_ITEM_LAUNCH, Menu.NONE, R.string.unfreeze_and_launch);
            } else {
                menu.add(Menu.NONE, MENU_ITEM_FREEZE, Menu.NONE, R.string.freeze_app);
                if (mSelectedApp.isSuspended()) {
                    menu.add(Menu.NONE, MENU_ITEM_UNSUSPEND, Menu.NONE, R.string.unsuspend_app);
                } else {
                    menu.add(Menu.NONE, MENU_ITEM_SUSPEND, Menu.NONE, R.string.suspend_app);
                    menu.add(Menu.NONE, MENU_ITEM_LAUNCH, Menu.NONE, R.string.launch);
                }
            }
            menu.add(Menu.NONE, MENU_ITEM_MANAGE, Menu.NONE, R.string.manage_app);
            menu.add(Menu.NONE, MENU_ITEM_GROUPS, Menu.NONE, R.string.batch_add_to_group);
            // Cross-profile widget / packages settings is also limited to work profile
            MenuItem crossProfileWdiegt =
                    menu.add(Menu.NONE, MENU_ITEM_ALLOW_CROSS_PROFILE_WIDGET, Menu.NONE,
                            R.string.allow_cross_profile_widgets);
            crossProfileWdiegt.setCheckable(true);
            crossProfileWdiegt.setChecked(
                    mCrossProfileWidgetProviders.contains(mSelectedApp.getPackageName()));

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MenuItem crossProfileInteraction =
                        menu.add(Menu.NONE, MENU_ITEM_ALLOW_CROSS_PROFILE_INTERACTION, Menu.NONE,
                                R.string.allow_cross_profile_interaction);
                crossProfileInteraction.setCheckable(true);
                crossProfileInteraction.setChecked(
                        mCrossProfilePackages.contains(mSelectedApp.getPackageName()));
            }

            // TODO: If we implement God Mode (i.e. Shelter as device owner), we should
            // TODO: use two different lists to store auto freeze apps because we'll be
            // TODO: able to freeze apps in main profile.
            MenuItem autoFreeze = menu.add(Menu.NONE, MENU_ITEM_AUTO_FREEZE, Menu.NONE, R.string.auto_freeze);
            autoFreeze.setCheckable(true);
            autoFreeze.setChecked(
                    LocalStorageManager.getInstance().stringListContains(
                            LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, mSelectedApp.getPackageName()));
            menu.add(Menu.NONE, MENU_ITEM_CREATE_UNFREEZE_SHORTCUT, Menu.NONE, R.string.create_unfreeze_shortcut);
        } else {
            menu.add(Menu.NONE, MENU_ITEM_CLONE, Menu.NONE, R.string.clone_to_work_profile);
            if (!mSelectedApp.isSystem()) {
                menu.add(Menu.NONE, MENU_ITEM_MOVE_TO_WORK, Menu.NONE, R.string.move_to_work_profile);
                // Shelter has no power over the personal profile; Shizuku does
                if (SettingsManager.getInstance().getShizukuCloneEnabled()) {
                    if (mSelectedApp.getEnabled()) {
                        menu.add(Menu.NONE, MENU_ITEM_PERSONAL_FREEZE, Menu.NONE, R.string.personal_freeze);
                    } else {
                        menu.add(Menu.NONE, MENU_ITEM_PERSONAL_UNFREEZE, Menu.NONE, R.string.personal_unfreeze);
                    }
                }
            }
        }

        if (!mSelectedApp.isSystem()) {
            // We can't uninstall system apps in both cases
            // but we'll be able to "freeze" them
            menu.add(Menu.NONE, MENU_ITEM_UNINSTALL, Menu.NONE, R.string.uninstall_app);
        }

        if (menu.size() > 0) {
            // Only set title when the menu is not empty
            // this ensures that no menu will be shown
            // if no operation available
            menu.setHeaderTitle(
                    getString(R.string.app_context_menu_title, mSelectedApp.getLabel()));
        }
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        if (mSelectedApp == null) return false;

        switch (item.getItemId()) {
            case MENU_ITEM_CLONE: {
                // Keep this variable intact while dialogs are shown
                final ApplicationInfoWrapper selectedApp = mSelectedApp;
                Runnable clone = () -> {
                    if (Utility.isMIUI() && !selectedApp.isSystem()) {
                        // Cannot clone non-system apps on MIUI
                        new AlertDialog.Builder(getContext())
                                .setMessage(R.string.miui_cannot_clone)
                                .setPositiveButton(android.R.string.ok, null)
                                .setNegativeButton(R.string.continue_anyway, (diag, button) ->
                                        installOrUninstall(selectedApp, true))
                                .show();
                    } else {
                        installOrUninstall(selectedApp, true);
                    }
                };
                // Into the work profile (with Shizuku or the installer): "Do you need a clone?" first
                if (mIsRemote) clone.run();
                else cloneToWorkAfterAdvice(java.util.Collections.singletonList(selectedApp), clone);
                return true;
            }
            case MENU_ITEM_UNINSTALL:
                installOrUninstall(mSelectedApp, false);
                return true;
            case MENU_ITEM_MOVE_TO_WORK: {
                final ApplicationInfoWrapper app = mSelectedApp;
                new AlertDialog.Builder(getContext())
                        .setTitle(R.string.move_to_work_profile)
                        .setMessage(getString(R.string.move_to_work_profile_desc, app.getLabel()))
                        .setPositiveButton(R.string.first_run_alert_continue, (dialog, which) -> {
                            mMovePending = app.getPackageName();
                            installOrUninstall(app, true);
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return true;
            }
            case MENU_ITEM_SUSPEND:
            case MENU_ITEM_UNSUSPEND:
                batchSetSuspended(java.util.Collections.singletonList(mSelectedApp),
                        item.getItemId() == MENU_ITEM_SUSPEND);
                return true;
            case MENU_ITEM_MANAGE:
                openManagePage(mSelectedApp);
                return true;
            case MENU_ITEM_PERSONAL_FREEZE:
            case MENU_ITEM_PERSONAL_UNFREEZE:
                setPersonalAppEnabled(mSelectedApp, item.getItemId() == MENU_ITEM_PERSONAL_UNFREEZE);
                return true;
            case MENU_ITEM_TIMED_UNFREEZE: {
                final ApplicationInfoWrapper app = mSelectedApp;
                final int[] minutes = new int[]{15, 60, 4 * 60, 12 * 60};
                new AlertDialog.Builder(getContext())
                        .setTitle(getString(R.string.timed_unfreeze_title, app.getLabel()))
                        .setItems(R.array.timed_unfreeze_choices, (dialog, which) -> {
                            Bundle args = new Bundle();
                            args.putString("package", app.getPackageName());
                            args.putInt("minutes", minutes[which]);
                            Bundle result = callService(
                                    net.typeblog.shelter.services.ServiceCommands.TIMED_UNFREEZE, args);
                            if (result != null && result.getBoolean("ok", false)) {
                                Toast.makeText(getContext(), getString(R.string.timed_unfreeze_done,
                                        app.getLabel()), Toast.LENGTH_SHORT).show();
                                refresh();
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return true;
            }
            case MENU_ITEM_GROUPS:
                showAddToGroupDialog(java.util.Collections.singletonList(mSelectedApp));
                return true;
            case MENU_ITEM_FREEZE:
                try {
                    mService.freezeApp(mSelectedApp);
                } catch (RemoteException e) {

                }
                Toast.makeText(getContext(),
                        getString(R.string.freeze_success, mSelectedApp.getLabel()), Toast.LENGTH_SHORT).show();
                refresh();
                return true;
            case MENU_ITEM_UNFREEZE: {
                final ApplicationInfoWrapper app = mSelectedApp;
                withFriction(app, () -> {
                    try {
                        mService.unfreezeApp(app);
                    } catch (RemoteException e) {

                    }
                    Toast.makeText(getContext(),
                            getString(R.string.unfreeze_success, app.getLabel()), Toast.LENGTH_SHORT).show();
                    Egg.hatch(getActivity());
                    refresh();
                });
                return true;
            }
            case MENU_ITEM_LAUNCH:
                if (mIsRemote && mSelectedApp.isHidden()) {
                    openApp(mSelectedApp);
                    return true;
                }
                // LAUNCH and UNFREEZE_AND_LAUNCH share the same ID
                // because the implementation of UNFREEZE_AND_LAUNCH in DummyActivity
                // will work for both
                Intent intent = new Intent(DummyActivity.UNFREEZE_AND_LAUNCH);
                intent.setComponent(new ComponentName(getContext(), DummyActivity.class));
                intent.putExtra("packageName", mSelectedApp.getPackageName());
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                DummyActivity.registerSameProcessRequest(intent);
                startActivity(intent);
                return true;
            case MENU_ITEM_CREATE_UNFREEZE_SHORTCUT:
                loadIconAndAddUnfreezeShortcut(mSelectedApp, null);
                return true;
            case MENU_ITEM_AUTO_FREEZE:
                boolean orig = LocalStorageManager.getInstance().stringListContains(
                        LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, mSelectedApp.getPackageName());

                if (!orig) {
                    LocalStorageManager.getInstance().appendStringList(
                            LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, mSelectedApp.getPackageName());
                } else {
                    LocalStorageManager.getInstance().removeFromStringList(
                            LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, mSelectedApp.getPackageName());
                }
                syncAutoFreezeList();
                // The widget shows the Auto Freeze list: update it now, not at the next reload
                if (mIsRemote && mAdapter != null) updateWidgetData(mAdapter.getAllItems());
                return true;
            case MENU_ITEM_ALLOW_CROSS_PROFILE_WIDGET: {
                boolean newState = !item.isChecked();
                try {
                    if (mService.setCrossProfileWidgetProviderEnabled(mSelectedApp.getPackageName(), newState)) {
                        item.setChecked(newState);

                        // Update the cached list of all cross-profile widget providers
                        if (newState) {
                            mCrossProfileWidgetProviders.add(mSelectedApp.getPackageName());
                        } else {
                            mCrossProfileWidgetProviders.remove(mSelectedApp.getPackageName());
                        }
                    }
                } catch (RemoteException e) {

                }
                return true;
            }
            case MENU_ITEM_ALLOW_CROSS_PROFILE_INTERACTION: {
                boolean newState = !item.isChecked();
                if (newState) {
                    mCrossProfilePackages.add(mSelectedApp.getPackageName());
                } else {
                    mCrossProfilePackages.remove(mSelectedApp.getPackageName());
                }
                try {
                    mService.setCrossProfilePackages(new ArrayList<>(mCrossProfilePackages));
                    item.setChecked(newState);
                } catch (RemoteException ignored) {

                }
                return true;
            }
        }

        return super.onContextItemSelected(item);
    }

    // "Do you need a clone?" (App care): WhatsApp, Telegram and others hold a second account by
    // themselves. Says so before they are cloned into the work profile, as the Plus pages do; runs
    // "proceed" right away when there is nothing to say.
    private void cloneToWorkAfterAdvice(List<ApplicationInfoWrapper> apps, Runnable proceed) {
        List<String> pkgs = new ArrayList<>();
        for (ApplicationInfoWrapper app : apps) pkgs.add(app.getPackageName());
        CloneHelper.adviseThen(requireContext(), pkgs, () -> {
            if (isAdded()) proceed.run();
        });
    }

    void installOrUninstall(final ApplicationInfoWrapper app, final boolean isInstall) {
        mSelectedApp = null;
        if (isInstall && !app.isSystem() && SettingsManager.getInstance().getShizukuCloneEnabled()) {
            cloneWithShizuku(app);
        } else {
            installOrUninstallWithSystemInstaller(app, isInstall);
        }
    }

    private void installOrUninstallWithSystemInstaller(final ApplicationInfoWrapper app, final boolean isInstall) {
        IAppInstallCallback.Stub callback = new IAppInstallCallback.Stub() {
            @Override
            public void callback(int result) {
                MainActivity.endOperation();
                runOnUiThread(() ->
                        installAppCallback(result, app, isInstall));
            }
        };

        try {
            // The system's installer UI is about to cover us; this is not the user leaving
            if (!app.isSystem()) MainActivity.beginOperation();
            DebugLog.d((isInstall ? "Cloning " : "Uninstalling ") + app.getPackageName()
                    + " using the system installer (list of work profile=" + mIsRemote + ")");
            if (isInstall) {
                ((MainActivity) getActivity()).getOtherService(mIsRemote)
                        .installApp(app, callback);
            } else {
                mService.uninstallApp(app, callback);
            }
        } catch (RemoteException | RuntimeException e) {
            MainActivity.endOperation();
            DebugLog.e("Could not start the operation on " + app.getPackageName(), e);
            Toast.makeText(getContext(), getString(R.string.install_failed, e.toString()), Toast.LENGTH_LONG).show();
        }
    }

    // Clone by making the installed package available to the other profile through Shizuku,
    // without involving the system's installer UI at all (see ShizukuHelper)
    private void cloneWithShizuku(final ApplicationInfoWrapper app) {
        final MainActivity activity = (MainActivity) getActivity();
        if (!ShizukuHelper.isAvailable()) {
            showShizukuFallbackDialog(app, getString(R.string.shizuku_not_running), true);
            return;
        }

        ShizukuHelper.requestPermission((granted) -> {
            if (!isAdded()) return;
            if (!granted) {
                showShizukuFallbackDialog(app, getString(R.string.shizuku_permission_denied));
                return;
            }

            // The app goes to the profile on the other side of this list
            int targetUser;
            try {
                // The shell is locked out of a managed profile unless its owner allows it
                activity.getWorkService().setShellAccessAllowed(true);
                targetUser = mIsRemote ? android.os.Process.myUid() / 100000 : activity.getWorkUserId();
            } catch (RemoteException | RuntimeException e) {
                DebugLog.e("Could not prepare the work profile for Shizuku", e);
                targetUser = -1;
            }

            if (targetUser < 0) {
                showShizukuFallbackDialog(app, getString(R.string.shizuku_clone_failed, "?"));
                return;
            }

            DebugLog.d("Cloning " + app.getPackageName() + " to user " + targetUser + " through Shizuku");
            Toast.makeText(getContext(), getString(R.string.shizuku_cloning, app.getLabel()), Toast.LENGTH_SHORT).show();
            ShizukuHelper.installExisting(app.getPackageName(), targetUser, (success, output) -> {
                if (!isAdded()) return;
                if (success) {
                    installAppCallback(Activity.RESULT_OK, app, true);
                } else {
                    showShizukuFallbackDialog(app, getString(R.string.shizuku_clone_failed, output));
                }
            });
        });
    }

    private void showShizukuFallbackDialog(final ApplicationInfoWrapper app, String message) {
        showShizukuFallbackDialog(app, message, false);
    }

    private void showShizukuFallbackDialog(final ApplicationInfoWrapper app, String message, boolean offerRestart) {
        // Whatever was lined up behind this app waits for the user's decision here
        mQueue.clear();
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext())
                .setMessage(message)
                .setPositiveButton(R.string.shizuku_use_system_installer, (dialog, which) ->
                        installOrUninstallWithSystemInstaller(app, true))
                .setNegativeButton(android.R.string.cancel, null);
        if (offerRestart) {
            builder.setNeutralButton(R.string.shizuku_restart_shelter, (dialog, which) ->
                    ((MainActivity) getActivity()).restartProcess());
        }
        builder.show();
    }

    void installAppCallback(int result, ApplicationInfoWrapper app, boolean isInstall) {
        if (!isAdded()) return;
        boolean moving = isInstall && app.getPackageName().equals(mMovePending);
        if (isInstall) mMovePending = null;
        if (result == Activity.RESULT_OK) {
            String message = getString(isInstall ? R.string.clone_success : R.string.uninstall_success);
            message = String.format(message, app.getLabel());
            Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
            LocalBroadcastManager.getInstance(getContext())
                    .sendBroadcast(new Intent(BROADCAST_REFRESH));
            // A copy into the work profile (with the installer or Shizuku), for "Your stats"
            if (isInstall && !mIsRemote) {
                net.typeblog.shelter.plus.Stats.count(net.typeblog.shelter.plus.Stats.CLONES, 1);
            }
            if (moving) {
                // The clone is in place; now the copy in this profile can go
                installOrUninstallWithSystemInstaller(app, false);
                return;
            }
            if (isInstall && !mIsRemote && mQueue.isEmpty()) showNextSteps(app);
        } else if (result == ShelterService.RESULT_CANNOT_INSTALL_SYSTEM_APP) {
            Toast.makeText(getContext(),
                    getString(isInstall ? R.string.clone_fail_system_app :
                            R.string.uninstall_fail_system_app), Toast.LENGTH_SHORT).show();
        }
        nextInQueue();
    }

    // Freeze / unfreeze an app of the personal profile. Only the shell may do that, so this
    // needs Shizuku; "frozen" here means disabled, the closest thing the shell can do.
    private void setPersonalAppEnabled(final ApplicationInfoWrapper app, final boolean enabled) {
        // One swipe is enough to get here: never Settings, Shizuku, the phone app...
        if (!enabled && net.typeblog.shelter.plus.LifePersonal.neverOff(requireContext()).contains(app.getPackageName())) {
            Toast.makeText(getContext(), R.string.life_p_protected, Toast.LENGTH_LONG).show();
            return;
        }
        if (!ShizukuHelper.isAvailable()) {
            Toast.makeText(getContext(), R.string.shizuku_not_running, Toast.LENGTH_LONG).show();
            return;
        }
        ShizukuHelper.requestPermission((granted) -> {
            if (!isAdded()) return;
            if (!granted) {
                Toast.makeText(getContext(), R.string.shizuku_permission_denied, Toast.LENGTH_LONG).show();
                return;
            }
            final int userId = android.os.Process.myUid() / 100000;
            ShizukuHelper.runInShell((enabled ? "enable " : "disable ") + app.getPackageName(),
                    (shell) -> shell.setAppEnabled(app.getPackageName(), userId, enabled), (success, output) -> {
                        if (!isAdded()) return;
                        if (success) {
                            Toast.makeText(getContext(), getString(enabled ? R.string.unfreeze_success
                                    : R.string.freeze_success, app.getLabel()), Toast.LENGTH_SHORT).show();
                            refresh();
                        } else {
                            Toast.makeText(getContext(), getString(R.string.command_failed, output),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
        });
    }

    // ---- several apps at once ----
    private void startQueue(List<ApplicationInfoWrapper> apps, boolean isInstall) {
        mQueue.clear();
        mQueue.addAll(apps);
        mQueueIsInstall = isInstall;
        nextInQueue();
    }

    private void nextInQueue() {
        ApplicationInfoWrapper next = mQueue.poll();
        if (next != null) installOrUninstall(next, mQueueIsInstall);
    }

    private Bundle callService(String method, Bundle args) {
        try {
            Bundle result = mService.call(method, args);
            if (result != null && !result.getBoolean("ok", false)) {
                Toast.makeText(getContext(), getString(R.string.command_failed, result.getString("error")),
                        Toast.LENGTH_LONG).show();
            }
            return result;
        } catch (RemoteException | RuntimeException e) {
            DebugLog.e("Could not run " + method, e);
            Toast.makeText(getContext(), R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
            return null;
        }
    }

    // The automation inside the work profile (schedules, freeze after restart) works on its own
    // copy of the Auto Freeze list, since the main profile may not be running when it acts
    private void syncAutoFreezeList() {
        if (!mIsRemote || mService == null) return;
        try {
            Bundle args = new Bundle();
            args.putStringArray(net.typeblog.shelter.util.FreezeAutomation.PREF_LIST,
                    LocalStorageManager.getInstance().getStringList(
                            LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE));
            mService.call(net.typeblog.shelter.services.ServiceCommands.SET_AUTOMATION, args);
        } catch (RemoteException | RuntimeException e) {
            DebugLog.e("Could not pass the Auto Freeze list to the work profile", e);
        }
    }

    // The home screen widget shows the work apps from what is remembered here
    private void updateWidgetData(List<ApplicationInfoWrapper> apps) {
        final Context context = getContext();
        if (context == null) return;
        final Context appContext = context.getApplicationContext();
        try {
            net.typeblog.shelter.util.WidgetData.saveApps(appContext, apps);
            int requested = 0;
            java.util.List<String> autoFreeze = java.util.Arrays.asList(LocalStorageManager.getInstance()
                    .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE));
            for (final ApplicationInfoWrapper app : apps) {
                // The same apps WidgetData.saveApps() keeps: added ones and the Auto Freeze list
                boolean wanted = net.typeblog.shelter.plus.Plus.isAdded(app)
                        || autoFreeze.contains(app.getPackageName());
                if (!wanted || net.typeblog.shelter.util.WidgetData.hasIcon(appContext, app.getPackageName())) continue;
                if (++requested > 48) break;
                mService.loadIcon(app, new ILoadIconCallback.Stub() {
                    @Override
                    public void callback(Bitmap icon) {
                        net.typeblog.shelter.util.WidgetData.saveIcon(appContext, app.getPackageName(), icon);
                        net.typeblog.shelter.util.WidgetData.refresh(appContext);
                    }
                });
            }
            net.typeblog.shelter.util.WidgetData.refresh(appContext);
        } catch (RemoteException | RuntimeException e) {
            DebugLog.e("Could not update the widget data", e);
        }
    }

    // Columns for this width and style (grid: one tile per 100 dp; rows: two columns on tablets
    // and unfolded foldables). Turning the phone no longer rebuilds the screen (manifest), so
    // onConfigurationChanged() sets them again: the same kind of layout only changes its span,
    // another kind keeps the place in the list.
    private void applyLayoutManager(int widthDp) {
        if (mList == null) return;
        int span = ListStyle.grid() ? Math.max(3, widthDp / 100) : widthDp >= 600 ? 2 : 1;
        RecyclerView.LayoutManager current = mList.getLayoutManager();
        if (current instanceof androidx.recyclerview.widget.GridLayoutManager && span > 1) {
            ((androidx.recyclerview.widget.GridLayoutManager) current).setSpanCount(span);
            return;
        }
        if (current instanceof LinearLayoutManager && !(current instanceof androidx.recyclerview.widget.GridLayoutManager)
                && span == 1) return;
        int first = current instanceof LinearLayoutManager
                ? ((LinearLayoutManager) current).findFirstVisibleItemPosition() : RecyclerView.NO_POSITION;
        mList.setLayoutManager(span > 1 ? new androidx.recyclerview.widget.GridLayoutManager(getActivity(), span)
                : new LinearLayoutManager(getActivity()));
        if (first != RecyclerView.NO_POSITION) mList.scrollToPosition(first);
    }

    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyLayoutManager(newConfig.screenWidthDp);
    }

    private static String[] packagesOf(List<ApplicationInfoWrapper> apps) {
        return apps.stream().map(ApplicationInfoWrapper::getPackageName).toArray(String[]::new);
    }

    private void reportBatch(Bundle result, int total, int messageRes) {
        if (result == null || !result.getBoolean("ok", false)) return;
        String[] failed = result.getStringArray("failed");
        int done = total - (failed == null ? 0 : failed.length);
        Toast.makeText(getContext(), getResources().getQuantityString(messageRes, done, done), Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void batchSetFrozen(List<ApplicationInfoWrapper> apps, boolean frozen) {
        Bundle args = net.typeblog.shelter.services.ServiceCommands.packages(packagesOf(apps));
        args.putBoolean("frozen", frozen);
        reportBatch(callService(net.typeblog.shelter.services.ServiceCommands.SET_FROZEN, args), apps.size(),
                frozen ? R.plurals.batch_frozen : R.plurals.batch_unfrozen);
    }

    private void batchSetSuspended(List<ApplicationInfoWrapper> apps, boolean suspended) {
        Bundle args = net.typeblog.shelter.services.ServiceCommands.packages(packagesOf(apps));
        args.putBoolean("suspended", suspended);
        reportBatch(callService(net.typeblog.shelter.services.ServiceCommands.SET_SUSPENDED, args), apps.size(),
                suspended ? R.plurals.batch_suspended : R.plurals.batch_unsuspended);
    }

    private void applySortAndFilter() {
        if (mAdapter == null) return;
        LocalStorageManager storage = LocalStorageManager.getInstance();
        mAdapter.setSortAndFilter(storage.getInt(PREF_SORT, AppListAdapter.SORT_FROZEN_LAST),
                storage.getInt(PREF_FILTER, AppListAdapter.FILTER_ALL));
    }

    // ---- groups ----
    private void showAddToGroupDialog(List<ApplicationInfoWrapper> apps) {
        final List<String> packages = java.util.Arrays.asList(packagesOf(apps));
        final String[] existing = net.typeblog.shelter.util.AppGroups.names();
        final String[] items = new String[existing.length + 1];
        System.arraycopy(existing, 0, items, 0, existing.length);
        items[existing.length] = getString(R.string.group_new);
        new AlertDialog.Builder(getContext())
                .setTitle(R.string.batch_add_to_group)
                .setItems(items, (dialog, which) -> {
                    if (which < existing.length) {
                        net.typeblog.shelter.util.AppGroups.add(existing[which], packages);
                        Toast.makeText(getContext(), getString(R.string.group_added, existing[which]),
                                Toast.LENGTH_SHORT).show();
                    } else {
                        final android.widget.EditText input = new android.widget.EditText(getContext());
                        input.setHint(R.string.group_name_hint);
                        input.setSingleLine();
                        new AlertDialog.Builder(getContext())
                                .setTitle(R.string.group_new)
                                .setView(input)
                                .setPositiveButton(android.R.string.ok, (d, w) -> {
                                    String name = net.typeblog.shelter.util.AppGroups.cleanName(input.getText().toString());
                                    if (name.isEmpty()) return;
                                    net.typeblog.shelter.util.AppGroups.add(name, packages);
                                    Toast.makeText(getContext(), getString(R.string.group_added, name),
                                            Toast.LENGTH_SHORT).show();
                                })
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- one app ----
    private void openManagePage(ApplicationInfoWrapper app) {
        MainActivity activity = (MainActivity) getActivity();
        if (activity == null || activity.getWorkService() == null) return;
        Intent intent = new Intent(activity, SettingsActivity.class);
        Bundle extras = new Bundle();
        extras.putBinder("profile_service", activity.getWorkService().asBinder());
        intent.putExtra("extras", extras);
        intent.putExtra("page", "manage");
        intent.putExtra("package", app.getPackageName());
        intent.putExtra("label", app.getLabel());
        startActivity(intent);
    }

    // What people usually want right after cloning an app into the work profile
    private void showNextSteps(final ApplicationInfoWrapper app) {
        if (!LocalStorageManager.getInstance().getBoolean(PREF_NEXT_STEPS, true)) return;
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        labels.add(getString(R.string.next_step_shortcut));
        actions.add(() -> loadIconAndAddUnfreezeShortcut(app, null));
        labels.add(getString(R.string.next_step_manage));
        actions.add(() -> openManagePage(app));
        if (Utility.isInputMethod(getContext(), app.getPackageName())) {
            labels.add(getString(R.string.next_step_keyboard));
            actions.add(() -> Utility.openWorkProfileSettings(getContext(), "keyboard", null));
        }
        new AlertDialog.Builder(getContext())
                .setTitle(getString(R.string.next_steps_title, app.getLabel()))
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setPositiveButton(R.string.next_steps_done, null)
                .setNeutralButton(R.string.next_steps_never, (dialog, which) ->
                        LocalStorageManager.getInstance().setBoolean(PREF_NEXT_STEPS, false))
                .show();
    }

    void loadIconAndAddUnfreezeShortcut(final ApplicationInfoWrapper app, final List<ApplicationInfoWrapper> linkedApps) {
        try {
            // Call the service to load the latest icon
            mService.loadIcon(app, new ILoadIconCallback.Stub() {
                @Override
                public void callback(Bitmap icon) {
                    runOnUiThread(() -> addUnfreezeShortcut(app, linkedApps, icon));
                }
            });
        } catch (RemoteException e) {
            // Ignore
        }
    }

    // One shortcut for each of the given apps. The launcher asks about every one of them, so
    // they are requested one after another (see ShortcutKeeper).
    void addShortcutPerApp(final List<ApplicationInfoWrapper> apps) {
        final Context context = getContext();
        if (context == null || apps.isEmpty()) return;
        final Context appContext = context.getApplicationContext();
        final List<net.typeblog.shelter.util.ShortcutKeeper.Record> records = new ArrayList<>();
        for (ApplicationInfoWrapper app : apps) {
            net.typeblog.shelter.util.ShortcutKeeper.Record record = new net.typeblog.shelter.util.ShortcutKeeper.Record();
            record.id = "shelter-" + app.getPackageName();
            record.packageName = app.getPackageName();
            record.label = app.getLabel();
            // Remembered by ShortcutKeeper once the launcher has added it (not if cancelled)
            records.add(record);
        }
        // The icons come from the work profile; fetch the ones that are not at hand yet
        final int[] waiting = new int[]{0};
        final Runnable start = () -> runOnUiThread(() ->
                net.typeblog.shelter.util.ShortcutKeeper.recreate(appContext, records));
        for (final ApplicationInfoWrapper app : apps) {
            if (net.typeblog.shelter.util.WidgetData.hasIcon(appContext, app.getPackageName())) continue;
            try {
                synchronized (waiting) {
                    waiting[0]++;
                }
                mService.loadIcon(app, new ILoadIconCallback.Stub() {
                    @Override
                    public void callback(Bitmap icon) {
                        net.typeblog.shelter.util.WidgetData.saveIcon(appContext, app.getPackageName(), icon);
                        boolean last;
                        synchronized (waiting) {
                            last = --waiting[0] == 0;
                        }
                        if (last) start.run();
                    }
                });
            } catch (RemoteException | RuntimeException e) {
                synchronized (waiting) {
                    waiting[0]--;
                }
            }
        }
        boolean nothingToFetch;
        synchronized (waiting) {
            nothingToFetch = waiting[0] == 0;
        }
        if (nothingToFetch) start.run();
    }

    void addUnfreezeShortcut(ApplicationInfoWrapper app, List<ApplicationInfoWrapper> linkedApps, Bitmap icon) {
        String id = "shelter-" + app.getPackageName();
        // First, create an Intent to be sent when clicking on the shortcut
        Intent launchIntent = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH);
        launchIntent.setComponent(new ComponentName(getContext(), DummyActivity.class));
        launchIntent.putExtra("packageName", app.getPackageName());
        if (linkedApps != null) {
            String appListStr = linkedApps.stream()
                    .map(ApplicationInfoWrapper::getPackageName).collect(Collectors.joining(","));
            id += appListStr.hashCode();
            // Multiple apps can be added so that
            // these "linked" apps are all unfrozen
            // before launching the main app
            // Note: PersistableBundle doesn't support String array lists inside them
            launchIntent.putExtra("linkedPackages", appListStr);
        }
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        // Its icon is kept, so that it can be put back if the launcher loses it
        if (!net.typeblog.shelter.util.WidgetData.hasIcon(getContext(), app.getPackageName())) {
            net.typeblog.shelter.util.WidgetData.saveIcon(getContext(), app.getPackageName(), icon);
        }

        // Then tell the launcher to add the shortcut. It is remembered (ShortcutKeeper) only
        // when the launcher has added it, not when the user cancels.
        Utility.createLauncherShortcut(getContext(), launchIntent,
                Icon.createWithBitmap(Utility.badgeWorkIcon(getContext(), icon)), id,
                app.getLabel(), net.typeblog.shelter.util.ShortcutKeeper.whenPinned(getContext(), id,
                        app.getPackageName(), app.getLabel(), launchIntent.getStringExtra("linkedPackages")));
    }
}
