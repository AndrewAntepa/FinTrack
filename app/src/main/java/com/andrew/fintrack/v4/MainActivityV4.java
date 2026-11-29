package com.andrew.fintrack.v4;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import com.andrew.fintrack.MainActivity;
import com.andrew.fintrack.R;
import com.andrew.fintrack.auth.AuthManager;
import com.andrew.fintrack.auth.PairingActivity;
import com.andrew.fintrack.sync.SyncScheduler;
import com.andrew.fintrack.sync.SyncState;
import com.andrew.fintrack.v4.fragments.AiAnalysisFragment;
import com.andrew.fintrack.v4.fragments.BudgetsFragment;
import com.andrew.fintrack.v4.fragments.CalendarFragment;
import com.andrew.fintrack.v4.fragments.CategoriesFragment;
import com.andrew.fintrack.v4.fragments.DebtsFragment;
import com.andrew.fintrack.v4.fragments.GoalsFragment;
import com.andrew.fintrack.v4.fragments.OverviewFragment;
import com.andrew.fintrack.v4.fragments.PlaceholderFragment;
import com.andrew.fintrack.v4.fragments.RecurringFragment;
import com.andrew.fintrack.v4.fragments.SummaryFragment;
import com.andrew.fintrack.v4.fragments.TransactionsFragment;
import com.andrew.fintrack.v4.sheets.AddTransactionSheet;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomappbar.BottomAppBar;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Olive 4.0 launcher shell (stages 2a–2c): three hubs + "Ещё" and a central
 * FAB. The Accounting/Overview tab renders real read-only data; the other tabs
 * are being migrated. The legacy MainActivity remains available from "Ещё".
 */
public class MainActivityV4 extends BaseActivity {
    private static final String STATE_HUB = "state_hub";

    private enum Hub {
        ACCOUNTING("Учёт", Arrays.asList("Обзор", "Календарь", "Операции")),
        ANALYTICS("Аналитика", Arrays.asList("Сводка", "Категории", "ИИ-анализ")),
        PLANNING("Планирование", Arrays.asList("Цели", "Бюджеты", "Регулярные", "Долги")),
        MORE("Ещё", Collections.emptyList());

        final String label;
        final List<String> tabs;

        Hub(String label, List<String> tabs) {
            this.label = label;
            this.tabs = tabs;
        }
    }

    private MaterialToolbar toolbar;
    private AppBarLayout appBar;
    private TabLayout tabLayout;
    private ViewPager2 viewPager;
    private View contentFrame;
    private View moreScroll;
    private BottomAppBar bottomBar;
    private FloatingActionButton fab;

    private LinearLayout navAccounting;
    private LinearLayout navAnalytics;
    private LinearLayout navPlanning;
    private LinearLayout navMore;
    private ImageView navAccountingIcon;
    private ImageView navAnalyticsIcon;
    private ImageView navPlanningIcon;
    private ImageView navMoreIcon;
    private TextView navAccountingLabel;
    private TextView navAnalyticsLabel;
    private TextView navPlanningLabel;
    private TextView navMoreLabel;

    private Hub currentHub = Hub.ACCOUNTING;
    private TabLayoutMediator tabMediator;

    private final SyncState.Listener syncStateListener =
            (status, syncAt, pushCount, pullCount) ->
                    runOnUiThread(() -> renderSyncStatus(status));

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!AuthManager.getInstance(this).isPaired()) {
            redirectToPairing();
            return;
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main_v4);

        bindViews();
        applyWindowInsets();
        setupToolbar();
        setupBottomNavigation();
        setupMoreRows();
        registerPagerCallback();

        if (savedInstanceState != null) {
            try {
                currentHub = Hub.valueOf(savedInstanceState.getString(STATE_HUB, Hub.ACCOUNTING.name()));
            } catch (IllegalArgumentException ignored) {
                currentHub = Hub.ACCOUNTING;
            }
        }
        selectHub(currentHub);

        // Stage 3a opens the add-operation bottom sheet. The legacy
        // AddTransactionActivity is kept as a fallback for unfinished flows.
        fab.setOnClickListener(view -> {
            if (getSupportFragmentManager().findFragmentByTag(AddTransactionSheet.TAG) == null) {
                new AddTransactionSheet().show(getSupportFragmentManager(), AddTransactionSheet.TAG);
            }
        });

        // Keep the existing synchronization lifecycle alive in the sandbox.
        SyncScheduler.schedulePeriodic(this);
        SyncScheduler.scheduleImmediate(this);
        SyncState.getInstance().addListener(syncStateListener);
        renderSyncStatus(SyncState.getInstance().getStatus());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (refreshThemeIfChanged()) {
            return;
        }
        if (!isFinishing() && !AuthManager.getInstance(this).isPaired()) {
            redirectToPairing();
        }
    }

    private void redirectToPairing() {
        Intent intent = new Intent(this, PairingActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void bindViews() {
        toolbar = findViewById(R.id.toolbar);
        appBar = findViewById(R.id.appBar);
        tabLayout = findViewById(R.id.tabLayout);
        viewPager = findViewById(R.id.viewPager);
        contentFrame = findViewById(R.id.contentFrame);
        moreScroll = findViewById(R.id.moreScroll);
        bottomBar = findViewById(R.id.bottomBar);
        fab = findViewById(R.id.fab);

        navAccounting = findViewById(R.id.navAccounting);
        navAnalytics = findViewById(R.id.navAnalytics);
        navPlanning = findViewById(R.id.navPlanning);
        navMore = findViewById(R.id.navMore);
        navAccountingIcon = findViewById(R.id.navAccountingIcon);
        navAnalyticsIcon = findViewById(R.id.navAnalyticsIcon);
        navPlanningIcon = findViewById(R.id.navPlanningIcon);
        navMoreIcon = findViewById(R.id.navMoreIcon);
        navAccountingLabel = findViewById(R.id.navAccountingLabel);
        navAnalyticsLabel = findViewById(R.id.navAnalyticsLabel);
        navPlanningLabel = findViewById(R.id.navPlanningLabel);
        navMoreLabel = findViewById(R.id.navMoreLabel);
    }

    private void applyWindowInsets() {
        View root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            appBar.setPadding(0, bars.top, 0, 0);
            bottomBar.setPadding(0, 0, 0, bars.bottom);
            contentFrame.setPadding(0, 0, 0, dp(88) + bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void setupToolbar() {
        toolbar.setOnMenuItemClickListener(this::onToolbarMenuItem);
        tintMenuItem(R.id.actionNotifications, ThemeManager.onSurfaceVariant(this));
        MenuItem avatar = toolbar.getMenu().findItem(R.id.actionAvatar);
        if (avatar != null && avatar.getActionView() != null) {
            avatar.getActionView().setOnClickListener(view -> Toast.makeText(this,
                    "Профиль FT — заготовка", Toast.LENGTH_SHORT).show());
        }
    }

    private boolean onToolbarMenuItem(MenuItem item) {
        if (item.getItemId() == R.id.actionNotifications) {
            Toast.makeText(this, "Уведомления — заготовка", Toast.LENGTH_SHORT).show();
            return true;
        }
        if (item.getItemId() == R.id.actionSync) {
            startActivity(new Intent(this, SyncStatusActivityV4.class));
            return true;
        }
        return false;
    }

    private void tintMenuItem(int itemId, int color) {
        MenuItem item = toolbar.getMenu().findItem(itemId);
        if (item == null || item.getIcon() == null) {
            return;
        }
        Drawable icon = DrawableCompat.wrap(item.getIcon()).mutate();
        DrawableCompat.setTint(icon, color);
        item.setIcon(icon);
    }

    private void setupBottomNavigation() {
        navAccounting.setOnClickListener(view -> selectHub(Hub.ACCOUNTING));
        navAnalytics.setOnClickListener(view -> selectHub(Hub.ANALYTICS));
        navPlanning.setOnClickListener(view -> selectHub(Hub.PLANNING));
        navMore.setOnClickListener(view -> selectHub(Hub.MORE));
    }

    private void setupMoreRows() {
        openActivity(R.id.moreAccounts, AccountsActivityV4.class);
        openActivity(R.id.moreSecurity, SecurityActivityV4.class);
        openActivity(R.id.moreBackup, BackupActivityV4.class);
        openActivity(R.id.moreSync, SyncStatusActivityV4.class);
        openActivity(R.id.moreCategories, CategoriesActivity.class);
        openActivity(R.id.moreTheme, ThemeSettingsActivity.class);
        openActivity(R.id.moreLegacy, MainActivity.class);
    }

    private void openActivity(int viewId, Class<?> activityClass) {
        View row = findViewById(viewId);
        if (row != null) {
            row.setOnClickListener(view ->
                    startActivity(new Intent(this, activityClass)));
        }
    }

    private void registerPagerCallback() {
        viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                if (currentHub != Hub.MORE) {
                    updateTitle(position);
                }
            }
        });
    }

    private void selectHub(Hub hub) {
        currentHub = hub;
        renderBottomNavigation();

        if (hub == Hub.MORE) {
            detachMediator();
            tabLayout.removeAllTabs();
            tabLayout.setVisibility(View.GONE);
            viewPager.setVisibility(View.GONE);
            moreScroll.setVisibility(View.VISIBLE);
            toolbar.setTitle("Ещё");
            toolbar.setSubtitle("Сервисы и настройки");
            return;
        }

        moreScroll.setVisibility(View.GONE);
        viewPager.setVisibility(View.VISIBLE);
        tabLayout.setVisibility(View.VISIBLE);
        detachMediator();
        tabLayout.removeAllTabs();

        // Planning has four Russian labels; fixed tabs squeeze/wrap them.
        // Scrollable keeps every label on one line.
        boolean scrollable = hub == Hub.PLANNING;
        tabLayout.setTabMode(scrollable ? TabLayout.MODE_SCROLLABLE : TabLayout.MODE_FIXED);
        tabLayout.setTabGravity(scrollable ? TabLayout.GRAVITY_CENTER : TabLayout.GRAVITY_FILL);

        HubPagerAdapter adapter = new HubPagerAdapter(this, hub);
        viewPager.setAdapter(adapter);
        tabMediator = new TabLayoutMediator(tabLayout, viewPager,
                (tab, position) -> tab.setText(hub.tabs.get(position)));
        tabMediator.attach();
        viewPager.setCurrentItem(0, false);
        updateTitle(0);
    }

    private void updateTitle(int tabPosition) {
        if (currentHub == Hub.MORE || currentHub.tabs.isEmpty()) {
            return;
        }
        int index = Math.max(0, Math.min(tabPosition, currentHub.tabs.size() - 1));
        toolbar.setTitle(currentHub.tabs.get(index));
        toolbar.setSubtitle(currentHub.label + " · FinTrack");
    }

    private void renderBottomNavigation() {
        styleNavItem(navAccounting, navAccountingIcon, navAccountingLabel,
                currentHub == Hub.ACCOUNTING);
        styleNavItem(navAnalytics, navAnalyticsIcon, navAnalyticsLabel,
                currentHub == Hub.ANALYTICS);
        styleNavItem(navPlanning, navPlanningIcon, navPlanningLabel,
                currentHub == Hub.PLANNING);
        styleNavItem(navMore, navMoreIcon, navMoreLabel,
                currentHub == Hub.MORE);
    }

    private void styleNavItem(LinearLayout item, ImageView icon, TextView label, boolean selected) {
        int selectedColor = ThemeManager.onSecondaryContainer(this);
        int normalColor = ThemeManager.onSurfaceVariant(this);
        item.setBackgroundResource(selected ? R.drawable.bg_nav_selected : 0);
        icon.setColorFilter(selected ? selectedColor : normalColor);
        label.setTextColor(selected ? selectedColor : normalColor);
    }

    private void renderSyncStatus(SyncState.Status status) {
        int iconRes;
        int color;
        switch (status) {
            case SYNCING:
                iconRes = R.drawable.ic_sync;
                color = ThemeManager.primary(this);
                break;
            case SUCCESS:
                iconRes = R.drawable.ic_cloud_done;
                color = ContextCompat.getColor(this, R.color.income_green);
                break;
            case ERROR:
                iconRes = R.drawable.ic_error;
                color = ContextCompat.getColor(this, R.color.expense_red);
                break;
            case IDLE:
            case OFFLINE:
            case NOT_PAIRED:
            default:
                iconRes = R.drawable.ic_cloud_off;
                color = ThemeManager.onSurfaceVariant(this);
                break;
        }

        MenuItem syncItem = toolbar.getMenu().findItem(R.id.actionSync);
        if (syncItem == null) {
            return;
        }
        Drawable icon = ContextCompat.getDrawable(this, iconRes);
        if (icon != null) {
            icon = DrawableCompat.wrap(icon).mutate();
            DrawableCompat.setTint(icon, color);
            syncItem.setIcon(icon);
        }
    }

    private void detachMediator() {
        if (tabMediator != null) {
            tabMediator.detach();
            tabMediator = null;
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_HUB, currentHub.name());
    }

    @Override
    protected void onDestroy() {
        detachMediator();
        SyncState.getInstance().removeListener(syncStateListener);
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class HubPagerAdapter extends FragmentStateAdapter {
        private final Hub hub;

        HubPagerAdapter(FragmentActivity activity, Hub hub) {
            super(activity);
            this.hub = hub;
        }

        @NonNull
        @Override
        public Fragment createFragment(int position) {
            if (hub == Hub.ACCOUNTING) {
                if (position == 0) {
                    return new OverviewFragment();
                }
                if (position == 1) {
                    return new CalendarFragment();
                }
                if (position == 2) {
                    return new TransactionsFragment();
                }
            }
            if (hub == Hub.ANALYTICS) {
                if (position == 0) {
                    return new SummaryFragment();
                }
                if (position == 1) {
                    return new CategoriesFragment();
                }
                if (position == 2) {
                    return new AiAnalysisFragment();
                }
            }
            if (hub == Hub.PLANNING) {
                if (position == 0) {
                    return new GoalsFragment();
                }
                if (position == 1) {
                    return new BudgetsFragment();
                }
                if (position == 2) {
                    return new RecurringFragment();
                }
                if (position == 3) {
                    return new DebtsFragment();
                }
            }
            return PlaceholderFragment.newInstance(hub.tabs.get(position));
        }

        @Override
        public int getItemCount() {
            return hub.tabs.size();
        }
    }
}
