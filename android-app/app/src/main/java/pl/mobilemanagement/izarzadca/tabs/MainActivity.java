package pl.mobilemanagement.izarzadca.tabs;

import pl.mobilemanagement.izarzadca.presupuesto.PresupuestoFragment;
import pl.mobilemanagement.izarzadca.receptionist.ReceptionistTabFragment;
import android.Manifest;
import android.app.Dialog;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.ViewModelProviders;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationView;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import javax.inject.Inject;

import io.intercom.android.sdk.Intercom;
import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.MyFirebaseMessagingService;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.common.BackHandlerInterface;
import pl.mobilemanagement.izarzadca.common.invite.InviteFriendActivity;
import pl.mobilemanagement.izarzadca.common.notification.ServiceAppCalendarReminderReceiver;
import pl.mobilemanagement.izarzadca.common.notification.ServiceAreaNotificationHelper;
import pl.mobilemanagement.izarzadca.common.notification.WhatsAppInviteCampaign;
import pl.mobilemanagement.izarzadca.common.di.api.UnauthorizedApi;
import pl.mobilemanagement.izarzadca.common.model.api.DistanceArea;
import pl.mobilemanagement.izarzadca.common.model.api.SimpleServiceModel;
import pl.mobilemanagement.izarzadca.common.user.profile.UserProfile;
import pl.mobilemanagement.izarzadca.common.user.profile.UserService;
import pl.mobilemanagement.izarzadca.tabs.profile.api.ProfileApi;
import pl.mobilemanagement.izarzadca.tabs.profile.api.ServiceAreaUpdateRequest;
import pl.mobilemanagement.izarzadca.tabs.profile.edit.model.UpdateProviderApiModel;
import pl.mobilemanagement.izarzadca.tabs.profile.edit.model.UpdateUserApiModel;
import retrofit2.adapter.rxjava.HttpException;
import rx.Observable;
import rx.Subscription;

import pl.mobilemanagement.izarzadca.common.invite.contact.InviteType;
import pl.mobilemanagement.izarzadca.common.di.DaggerViewModelFactory;
import pl.mobilemanagement.izarzadca.common.notification.api.NotificationRegisterService;
import pl.mobilemanagement.izarzadca.common.user.LogoutService;
import pl.mobilemanagement.izarzadca.common.user.token.AccountTypeDataSource;
import pl.mobilemanagement.izarzadca.common.user.token.TokenDataSource;
import pl.mobilemanagement.izarzadca.common.viewpager.TitledTabFragment;
import pl.mobilemanagement.izarzadca.databinding.ActivityMainBinding;
import pl.mobilemanagement.izarzadca.start_screen.LoginOrRegisterActivity;
import pl.mobilemanagement.izarzadca.tabs.file_manager.FileManagerFragment;
import pl.mobilemanagement.izarzadca.tabs.myorders.MyOrdersTabFragment;
import pl.mobilemanagement.izarzadca.tabs.myservices.MyServicesTabFragment;
import pl.mobilemanagement.izarzadca.tabs.orderservice.OrderServiceTabFragment;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.place.DifferentAddressActivity;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.place.model.AddressPlace;
import pl.mobilemanagement.izarzadca.tabs.profile.ProfileTabFragment;
import pl.mobilemanagement.izarzadca.tabs.profile.promote.PromotionWizardActivity;
import pl.mobilemanagement.izarzadca.tabs.profile.community.Bills;
import pl.mobilemanagement.izarzadca.tabs.profile.community.FailureReport;
import pl.mobilemanagement.izarzadca.tabs.profile.community.Messages;
import pl.mobilemanagement.izarzadca.tabs.profile.community.MetersFragment;
import pl.mobilemanagement.izarzadca.tabs.profile.community.ProfileCommunity;
import pl.mobilemanagement.izarzadca.tabs.profile.community.tabs.CommunityManagement;
import pl.mobilemanagement.izarzadca.tabs.profile.community.tabs.DocumentsAnnouncements;
import pl.mobilemanagement.izarzadca.tabs.profile.community.tabs.DocumentsApplications;
import pl.mobilemanagement.izarzadca.tabs.profile.community.tabs.home.HomeTabFragment;
import pl.mobilemanagement.izarzadca.tabs.profile.community.tabs.home.models.Apartment;
import pl.mobilemanagement.izarzadca.tools.EarthlyLoadingDialog;
import pl.mobilemanagement.izarzadca.tools.api.ApiErrorDialogHelper;
import pl.mobilemanagement.izarzadca.tools.api.progress.ProgressHelper;
import pl.mobilemanagement.izarzadca.tools.rx.Rx;
import rx.functions.Action0;

public class MainActivity extends AppCompatActivity implements View.OnClickListener {

    public static final int REQ_SET_DIFFERENT_ADDRESS = 1;
    public static final int TAB_TO_SELECT = 333;

    public static final String EXTRA_TAB_TO_OPEN = "TAB_TO_OPEN";

    private static final String SAVED_CURRENT_TAB_POSITION = "saved_current_tab";

    public static MainActivity instance;

    public int selectedTabId = 0;

    View divider;
    NavigationView navigationView;
    BottomNavigationView bottom;
    VideoView adsView;
    DrawerLayout drawerLayout;
    Toolbar toolbar;
    TextView btnLogout;

    @Inject
    NotificationRegisterService notificationRegisterService;

    @Inject
    LogoutService logoutService;

    @Inject
    TokenDataSource tokenDataSource;

    @Inject
    AccountTypeDataSource accountTypeDataSource;

    @Inject UnauthorizedApi unauthorizedApi;
    @Inject ProfileApi profileApi;
    @Inject UserService userService;
    private Subscription serviceAreaSubscription;
    private Subscription serviceAreaProfileSubscription;


    @Inject
    DaggerViewModelFactory viewModelFactory;

    public MainActivityViewModel viewModel;

    private Fragment selectedTab;

    private MediaPlayer adsViewMediaPlayer;

    private EarthlyLoadingDialog earthlyDialog;
    private View activeNotificationBanner;
    private final Handler notificationBannerHandler = new Handler(Looper.getMainLooper());
    private Runnable dismissNotificationBanner;
    private boolean notificationReceiverRegistered = false;
    private final BroadcastReceiver notificationReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            showPremiumBlueNotificationBanner(intent);
        }
    };

    public static void startActivity(Context context, TabToMove tabToMove) {
        Intent startIntent = new Intent(context, MainActivity.class);
        startIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
        startIntent.putExtra(EXTRA_TAB_TO_OPEN, tabToMove);
        context.startActivity(startIntent);
    }

/*    public Observable<CheckIfCommunityMember> getCommunityInformation() {
        return communityApi.checkIfCommunityMember()
                .doOnNext(this::IfCommunity)
                .doOnError(this::showConnectionError)
                .onErrorResumeNext(throwable -> Observable.empty())
                .subscribeOn(Schedulers.io());
    }*/

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ActivityMainBinding binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        divider = binding.divider.getRoot();
        navigationView = binding.navigationView;
        bottom = binding.bottom;
        adsView = binding.bottomAds;
        drawerLayout = binding.drawerLayout;
        toolbar = binding.toolbar;
        btnLogout = binding.logout;
        binding.bottomAds.setOnTouchListener((v, event) -> onAdsClick());

        App.component.inject(this);

        viewModel = ViewModelProviders.of(this, viewModelFactory).get(MainActivityViewModel.class);

        initViews();
        if (accountIsInvalid() || isNeedToLogout()) {
            return;
        }
        notificationRegisterService.register(true, null);
        WhatsAppInviteCampaign.onSessionStart(this);
        addNavigationItemClickLister();
        instance = this;

        getSupportFragmentManager().addFragmentOnAttachListener((fragmentManager, fragment) -> {
            if (fragment instanceof CommunityManagement)
                setTitle(R.string.tab_my_community);
            else if (fragment instanceof TabFragment)
                setTitle(((TabFragment) fragment).getTitleResource());
            else if (fragment instanceof TitledTabFragment)
                setTitle(((TitledTabFragment) fragment).getTitleResource());

            if(fragment instanceof HomeTabFragment)
                bottom.setSelectedItemId(R.id.home);
            else if(fragment instanceof OrderServiceTabFragment)
                bottom.setSelectedItemId(R.id.request);
            else if(fragment instanceof MyOrdersTabFragment)
                bottom.setSelectedItemId(R.id.orders);
            else if(fragment instanceof MyServicesTabFragment)
                bottom.setSelectedItemId(R.id.my_services);
        });

        ActionBar actionBar = getSupportActionBar();
        if(actionBar != null) {
            actionBar.setHomeAsUpIndicator(R.drawable.arror_blue);
        }

        observe(savedInstanceState);
        if (getIntent().getBooleanExtra("open_service_area_picker", false)) {
            getIntent().removeExtra("open_service_area_picker");
            bottom.post(this::showServiceAreaPicker);
        }

        viewModel.loginIntercom();
        Intercom.client().setLauncherVisibility(Intercom.Visibility.GONE);

        drawerLayout.addDrawerListener(new DrawerLayout.DrawerListener() {
            @Override
            public void onDrawerOpened(@NonNull View drawerView) {
                Intercom.client().setLauncherVisibility(Intercom.Visibility.VISIBLE);
            }

            @Override
            public void onDrawerClosed(@NonNull View drawerView) {
                Intercom.client().setLauncherVisibility(Intercom.Visibility.GONE);
            }

            @Override
            public void onDrawerStateChanged(int newState) {

            }

            @Override
            public void onDrawerSlide(@NonNull View drawerView, float slideOffset) {

            }
        });
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.logout) {
            unregisterAndLogout();
        }
    }

    private boolean accountIsInvalid() {
        if (!accountTypeDataSource.isValidType()) {
            logout();
            return true;
        }
        return false;
    }

    private boolean isNeedToLogout() {
        if (accountTypeDataSource.isNeedToLogout()) {
            logout();
            return true;
        }
        return false;
    }

    private void clearNotificationSessionState() {
        ServiceAppCalendarReminderReceiver.clearAll(this);
        WhatsAppInviteCampaign.cancelForLogout(this);
        MyFirebaseMessagingService.clearSessionNotificationState(this);
    }

    private void logout() {
        clearNotificationSessionState();
        Intercom.client().logout();
        logoutService.clearPersonalData();
        LoginOrRegisterActivity.startOnTop(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        initAdsBanner();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            showNotificationPermissionPromptIfNeeded();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!notificationReceiverRegistered) {
            IntentFilter filter = new IntentFilter(MyFirebaseMessagingService.ACTION_IN_APP_NOTIFICATION);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(notificationReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(notificationReceiver, filter);
            }
            notificationReceiverRegistered = true;
        }
    }

    @Override
    protected void onStop() {
        if (notificationReceiverRegistered) {
            unregisterReceiver(notificationReceiver);
            notificationReceiverRegistered = false;
        }
        dismissPremiumBlueNotificationBanner();
        super.onStop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        routeNotificationIntent(intent);
    }

    @Override
    protected void onPause() {
        super.onPause();
        releaseAdsView();
    }

    private void releaseAdsView() {
        if (adsViewMediaPlayer != null) {
            adsViewMediaPlayer.reset();
            adsViewMediaPlayer = null;
        }
    }

    private void initTabs(Bundle savedInstanceState, MainActivityViewModel.UserType userType) {
        final List<TabFragment> customerTabs = createTabs();
        selectedTabId = restoreSelectedTabAndReturnPos(savedInstanceState);
        addTabSelectedListener(customerTabs);
        setupTabLayout(selectedTabId, userType);
        // Handle notification taps that cold-start MainActivity after the tab UI is ready.
        routeNotificationIntent(getIntent());
    }

    private List<TabFragment> createTabs() {
        return Arrays.asList(
            new HomeTabFragment(),
            new OrderServiceTabFragment(),
            new MyOrdersTabFragment(),
            new MyServicesTabFragment(),
            new ReceptionistTabFragment()
        );
    }

    private void initViews() {
        setSupportActionBar(toolbar);
        initAdsBanner();
        btnLogout.setOnClickListener(this);
    }

    private void observe(Bundle savedInstanceState) {
        viewModel.getUserType().observe(this, userType -> {
            initTabs(savedInstanceState, userType);
        });
        viewModel.getLoading().observe(this, loading -> {
            if(loading)
                earthlyDialog = ProgressHelper.showEarthly(getSupportFragmentManager());
            else
                ProgressHelper.safeDismiss(earthlyDialog);
        });
        viewModel.getAiReceptionist().observe(this, enabled -> {
            if (bottom.getMenu().size() > 4) {
                bottom.getMenu().getItem(4).setVisible(Boolean.TRUE.equals(enabled));
            }
        });
        viewModel.isProfessional().observe(this, isProfessional -> {
            navigationView.getMenu().findItem(R.id.files).setVisible(isProfessional);
        });
    }

    private void initAdsBanner() {

        String path = "android.resource://" + getPackageName() + "/" + R.raw.ads_banner;
        Uri uri = Uri.parse(path);
        adsView.setVideoURI(uri);
        adsView.setOnPreparedListener(this::initMediaPlayer);
    }

    private void initMediaPlayer(MediaPlayer mp) {
        this.adsViewMediaPlayer = mp;
        mp.setLooping(true);
        mp.start();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
    }

    private int restoreSelectedTabAndReturnPos(Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            selectedTab = getCurrentFragment();
            return savedInstanceState.getInt(SAVED_CURRENT_TAB_POSITION);
        } else {
            return 0;
        }
    }

    public void startFix() {
        Fragment frx = new FailureReport();
        FragmentManager fragmentManager = getSupportFragmentManager();
        FragmentTransaction transaction = fragmentManager.beginTransaction();
        transaction.replace(R.id.main_frame, frx);
        transaction.addToBackStack(null);
        transaction.commit();
    }

    private void addNavigationItemClickLister() {
        notificationRegisterService.communityMemberCheck();
        navigationView.setNavigationItemSelectedListener(item -> {
            openItemInDrawer(item.getAlphabeticShortcut(), false);
            return true;
        });
    }

    private void unregisterAndLogout() {
        notificationRegisterService.register(false, new Action0() {
            @Override
            public void call() {
                logoutService.logoutRemovePushKey()
                        .compose(Rx.applySchedulersCompletable())
                        .subscribe(() -> {
                            clearNotificationSessionState();
                            Intercom.client().logout();
                            LoginOrRegisterActivity.startOnTop(MainActivity.this);
                            finish();
                        }, throwable -> ApiErrorDialogHelper.show(MainActivity.this, throwable));
            }
        });
    }

    public void openItemInDrawer(char alphabeticShortcut, boolean addToBackStack) {
        Fragment fragment = null;
        switch (alphabeticShortcut) {
            case 'r':
                drawerLayout.closeDrawer(GravityCompat.END);
                if (Boolean.TRUE.equals(viewModel.getAiReceptionist().getValue())) {
                    bottom.setSelectedItemId(R.id.receptionist);
                }
                return;
            case 'b':
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.tab_my_bills);

                fragment = new Bills();
                break;
            case 'u':
                // Presupuesto, parity with the iOS side-menu module
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.presupuesto_title);
                fragment = new PresupuestoFragment();
                break;
            case 't':
                // Meters (Liczniki), parity with the iOS side-menu module
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.meters_title);
                fragment = new MetersFragment();
                break;
            case 'c':
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.tab_my_community);
                fragment = new ProfileCommunity();
                break;
            case 'f':
                //FAULTS
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.tab_DocumentsApplications);
                fragment = new DocumentsApplications();
                break;
            case 'a':
                //Announcements
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.tab_DocumentsAnnouncements);
                fragment = new DocumentsAnnouncements();
                break;
            case 'p':
                //PROFILE
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.profile_name);
                fragment = new ProfileTabFragment();
                break;
            case 'o':
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.tab_my_community);
                fragment = new OrderServiceTabFragment();
                break;
            case 'k':
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.menu_messages_emails);
                fragment = new Messages();
                break;
            case 'm':
                drawerLayout.closeDrawer(GravityCompat.END);
                setTitle(R.string.file_manager);
                fragment = new FileManagerFragment();
                break;
            case 'x':
                Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://serviceapp.mobi/privacy"));
                startActivity(browserIntent);
                break;
        }

        if (fragment != null) {
            FragmentManager fragmentManager = getSupportFragmentManager();
            FragmentTransaction transaction = fragmentManager.beginTransaction();
            transaction.replace(R.id.main_frame, fragment);
            if (addToBackStack)
                transaction.addToBackStack(null);
            transaction.commit();
        }

        Log.i("Navigation", String.valueOf(alphabeticShortcut));
    }

    public void showCommunity() {
        //navigationView.getMenu().findItem(R.id.documents_bills).setVisible(true);
        navigationView.getMenu().findItem(R.id.documents_community).setVisible(true);
        navigationView.getMenu().findItem(R.id.faults).setVisible(true);
        navigationView.getMenu().findItem(R.id.announcments).setVisible(true);
        navigationView.getMenu().findItem(R.id.messages_emails).setVisible(true);
        navigationView.getMenu().findItem(R.id.files).setVisible(true);
    }

    private void setFragment(List<TabFragment> customerTabs, int position) {
        if(getCurrentFragment() != customerTabs.get(position)) {
            selectedTab = customerTabs.get(position);
            replaceFragment(customerTabs.get(position));
        }
    }

    private void addTabSelectedListener(final List<TabFragment> customerTabs) {
        bottom.setOnItemSelectedListener(item -> {
            switch (item.getItemId()) {
                case R.id.home:
                    setFragment(customerTabs, 0);
                    break;
                case R.id.request:
                    setFragment(customerTabs, 1);
                    break;
                case R.id.orders:
                    setFragment(customerTabs, 2);
                    break;
                case R.id.my_services:
                    setFragment(customerTabs, 3);
                    break;
                case R.id.receptionist:
                    setFragment(customerTabs, 4);
                    break;
            }
            return true;
        });
    }

    private boolean isTheSameType(TabFragment tabFragment) {
        return selectedTab != null && (selectedTab == tabFragment || selectedTab.getClass().equals(tabFragment.getClass()));
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.drawer_button) {
            drawerLayout.openDrawer(GravityCompat.END);
        }
        return super.onOptionsItemSelected(item);
    }

    public void openDrawer() {
        drawerLayout.openDrawer(GravityCompat.END);
    }

    private void setupTabLayout(int selectedTabId, MainActivityViewModel.UserType userType) {
        if(selectedTabId != 0) {
            bottom.setSelectedItemId(selectedTabId);
        }
        if (bottom.getMenu().size() > 4) {
            // Receptionist hidden by default; shown only when the user's
            // country has AI Receptionist = Yes in Dynamics.
            bottom.getMenu().getItem(4).setVisible(Boolean.TRUE.equals(viewModel.getAiReceptionist().getValue()));
        }
        switch (userType) {
            case APP_USER:
                bottom.getMenu().getItem(0).setVisible(false);
                bottom.getMenu().getItem(1).setVisible(true);
                bottom.getMenu().getItem(1).setVisible(true);
                bottom.getMenu().getItem(2).setVisible(true);
                bottom.getMenu().getItem(3).setVisible(false);
                if(selectedTabId == 0)
                    bottom.setSelectedItemId(R.id.request);
                break;
            case APP_USER_WITH_PROPERTY:
                bottom.getMenu().getItem(0).setVisible(true);
                bottom.getMenu().getItem(1).setVisible(true);
                bottom.getMenu().getItem(2).setVisible(true);
                bottom.getMenu().getItem(3).setVisible(false);
                if(selectedTabId == 0)
                    bottom.setSelectedItemId(R.id.home);
                break;
            case SERVICE_PROVIDER:
                bottom.getMenu().getItem(0).setVisible(false);
                bottom.getMenu().getItem(1).setVisible(true);
                bottom.getMenu().getItem(2).setVisible(true);
                bottom.getMenu().getItem(3).setVisible(true);
                if(selectedTabId == 0)
                    bottom.setSelectedItemId(R.id.my_services);
                break;
            case SERVICE_PROVIDER_WITH_PROPERTY:
                bottom.getMenu().getItem(0).setVisible(true);
                bottom.getMenu().getItem(1).setVisible(true);
                bottom.getMenu().getItem(2).setVisible(true);
                bottom.getMenu().getItem(3).setVisible(true);
                if(selectedTabId == 0)
                    bottom.setSelectedItemId(R.id.home);
                break;
        }
        routeNotificationIntent(getIntent());
    }

    private void showNotificationPermissionPromptIfNeeded() {
        android.content.SharedPreferences prefs = getSharedPreferences("serviceapp_notification_preferences", MODE_PRIVATE);
        if (prefs.getBoolean("pre_prompt_shown", false) || isFinishing() || isDestroyed()) return;
        prefs.edit().putBoolean("pre_prompt_shown", true).apply();

        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(notificationDp(24), notificationDp(22), notificationDp(24), notificationDp(22));
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(11, 22, 48), Color.rgb(19, 42, 78)});
        background.setCornerRadius(notificationDp(18));
        background.setStroke(notificationDp(1), Color.rgb(63, 156, 255));
        card.setBackground(background);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.serviceapp_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        card.addView(logo, new LinearLayout.LayoutParams(notificationDp(54), notificationDp(54)));

        TextView title = new TextView(this);
        title.setText(getString(R.string.app_name));
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.poppins_bold));
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = notificationDp(12);
        card.addView(title, titleParams);

        TextView body = new TextView(this);
        body.setText(R.string.notif_prompt_body);
        body.setTextColor(Color.rgb(230, 235, 244));
        body.setTextSize(14);
        body.setGravity(Gravity.CENTER);
        body.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.poppins_regular));
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, -2);
        bodyParams.topMargin = notificationDp(10);
        card.addView(body, bodyParams);

        android.widget.Button allow = new android.widget.Button(this);
        allow.setText(R.string.notif_prompt_allow);
        allow.setTextColor(Color.WHITE);
        allow.setAllCaps(false);
        allow.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.poppins_medium));
        GradientDrawable allowBackground = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.rgb(63, 156, 255), Color.rgb(0, 198, 255)});
        allowBackground.setCornerRadius(notificationDp(10));
        allow.setBackground(allowBackground);
        LinearLayout.LayoutParams allowParams = new LinearLayout.LayoutParams(-1, notificationDp(48));
        allowParams.topMargin = notificationDp(18);
        card.addView(allow, allowParams);

        TextView later = new TextView(this);
        later.setText(R.string.notif_prompt_later);
        later.setTextColor(Color.rgb(190, 205, 225));
        later.setTextSize(13);
        later.setGravity(Gravity.CENTER);
        later.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.poppins_medium));
        LinearLayout.LayoutParams laterParams = new LinearLayout.LayoutParams(-1, notificationDp(42));
        laterParams.topMargin = notificationDp(4);
        card.addView(later, laterParams);

        dialog.setContentView(card);
        dialog.setCancelable(true);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
            lp.copyFrom(window.getAttributes());
            lp.width = getResources().getDisplayMetrics().widthPixels - notificationDp(40);
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.dimAmount = 0.60f;
            window.setAttributes(lp);
        }
        allow.setOnClickListener(v -> {
            dialog.dismiss();
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        });
        later.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(getResources().getDisplayMetrics().widthPixels - notificationDp(40),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private int notificationDp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void showPremiumBlueNotificationBanner(Intent source) {
        if (source == null || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return;
        String title = source.getStringExtra(MyFirebaseMessagingService.EXTRA_TITLE);
        String body = source.getStringExtra(MyFirebaseMessagingService.EXTRA_BODY);
        if ((title == null || title.isEmpty()) && (body == null || body.isEmpty())) return;
        FrameLayout root = findViewById(android.R.id.content);
        if (root == null) return;
        dismissPremiumBlueNotificationBanner();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(0, notificationDp(12), notificationDp(10), notificationDp(12));
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(11, 26, 58), Color.rgb(18, 49, 108)});
        background.setCornerRadius(notificationDp(18));
        background.setStroke(notificationDp(1), Color.rgb(63, 156, 255));
        card.setBackground(background);
        card.setElevation(notificationDp(16));
        card.setAlpha(0f);
        card.setTranslationY(-notificationDp(120));

        View accent = new View(this);
        accent.setBackgroundColor(Color.rgb(89, 201, 247));
        LinearLayout.LayoutParams accentParams = new LinearLayout.LayoutParams(notificationDp(4), -1);
        accentParams.rightMargin = notificationDp(12);
        card.addView(accent, accentParams);

        FrameLayout logoBadge = new FrameLayout(this);
        GradientDrawable badgeBackground = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(26, 91, 164), Color.rgb(9, 35, 77)});
        badgeBackground.setShape(GradientDrawable.OVAL);
        badgeBackground.setStroke(notificationDp(1), Color.rgb(63, 156, 255));
        logoBadge.setBackground(badgeBackground);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.serviceapp_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams logoImageParams = new FrameLayout.LayoutParams(notificationDp(28), notificationDp(28), Gravity.CENTER);
        logoBadge.addView(logo, logoImageParams);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(notificationDp(40), notificationDp(40));
        badgeParams.rightMargin = notificationDp(12);
        card.addView(logoBadge, badgeParams);

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);

        TextView meta = new TextView(this);
        meta.setText("ServiceApp  •  " + getString(R.string.notif_now_label));
        meta.setTextColor(Color.rgb(125, 211, 252));
        meta.setTextSize(11);
        meta.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.poppins_medium));
        copy.addView(meta, new LinearLayout.LayoutParams(-1, -2));

        TextView heading = new TextView(this);
        heading.setText(title == null || title.isEmpty() ? getString(R.string.app_name) : title);
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(14.5f);
        heading.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.poppins_bold));
        heading.setMaxLines(2);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = notificationDp(2);
        copy.addView(heading, headingParams);

        if (body != null && !body.trim().isEmpty()) {
            TextView message = new TextView(this);
            message.setText(body);
            message.setTextColor(Color.rgb(214, 226, 245));
            message.setTextSize(13);
            message.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.poppins_regular));
            message.setMaxLines(3);
            message.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(-1, -2);
            messageParams.topMargin = notificationDp(2);
            copy.addView(message, messageParams);
        }
        card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));

        TextView close = new TextView(this);
        close.setText("×");
        close.setTextColor(Color.WHITE);
        close.setAlpha(0.78f);
        close.setTextSize(22);
        close.setGravity(Gravity.CENTER);
        card.addView(close, new LinearLayout.LayoutParams(notificationDp(26), notificationDp(30)));
        close.setOnClickListener(v -> dismissPremiumBlueNotificationBanner());

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        params.leftMargin = notificationDp(14);
        params.rightMargin = notificationDp(14);
        params.topMargin = notificationDp(8);
        root.addView(card, params);
        activeNotificationBanner = card;
        card.animate().alpha(1f).translationY(0).setDuration(360).start();

        card.setOnClickListener(v -> {
            dismissPremiumBlueNotificationBanner();
            routeNotificationIntent(source);
        });
        card.setOnTouchListener(new View.OnTouchListener() {
            private float downY;
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    downY = event.getRawY();
                    return false;
                }
                if (event.getAction() == MotionEvent.ACTION_UP && downY - event.getRawY() > notificationDp(36)) {
                    dismissPremiumBlueNotificationBanner();
                    return true;
                }
                return false;
            }
        });
        dismissNotificationBanner = this::dismissPremiumBlueNotificationBanner;
        notificationBannerHandler.postDelayed(dismissNotificationBanner, 5000);
    }

    private void dismissPremiumBlueNotificationBanner() {
        if (dismissNotificationBanner != null) {
            notificationBannerHandler.removeCallbacks(dismissNotificationBanner);
            dismissNotificationBanner = null;
        }
        if (activeNotificationBanner != null) {
            View banner = activeNotificationBanner;
            activeNotificationBanner = null;
            banner.animate().alpha(0f).translationY(-notificationDp(60)).setDuration(220)
                    .withEndAction(() -> {
                        if (banner.getParent() instanceof ViewGroup) {
                            ((ViewGroup) banner.getParent()).removeView(banner);
                        }
                    }).start();
        }
    }

    private void routeNotificationIntent(Intent source) {
        if (source == null || bottom == null) return;
        String type = source.getStringExtra(MyFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE);
        if (type == null || type.isEmpty()) type = source.getStringExtra("type");
        if (type == null || type.isEmpty()) type = source.getStringExtra("Type");
        if (type == null || type.isEmpty()) type = source.getStringExtra("notificationType");
        if (type == null || type.isEmpty()) type = source.getStringExtra("NotificationType");
        if (type == null || type.isEmpty()) type = source.getStringExtra("eventType");
        if (type == null) type = "";
        type = type.toLowerCase(java.util.Locale.ROOT);
        if ("6".equals(source.getStringExtra(MyFirebaseMessagingService.ALERT))) {
            openItemInDrawer('a', false);
            return;
        }
        switch (type) {
            case "geofence_arrival":
            case "arrival":
            case "arrival_wakeup":
            case "arrival_resume":
                // Day-of-visit alarm opens the app so the existing consent-bound
                // arrival manager can reconcile today's active orders.
                pl.mobilemanagement.izarzadca.arrival.ArrivalGeofenceManager.start(getApplicationContext());
                bottom.setSelectedItemId(R.id.orders);
                break;
            case "orderaccepted":
            case "order_accepted":
            case "ordercompleted":
            case "order_completed":
            case "orderexpired":
            case "order_expired":
            case "servicecalendarreminder":
            case "calendar_reminder":
                bottom.setSelectedItemId(R.id.orders);
                break;
            case "newenquiry":
            case "new_enquiry":
            case "geofence_demand":
            case "demand":
                bottom.setSelectedItemId(R.id.my_services);
                showServiceAreaPicker();
                break;
            case "promotionreminder":
            case "promotion_reminder":
                if (accountTypeDataSource.getAccountType() != null
                        && accountTypeDataSource.getAccountType().isProvider()) {
                    startActivity(new Intent(this, PromotionWizardActivity.class));
                }
                break;
            case "servicepromotion":
            case "service_promotion":
            case "partner_proximity":
            case "partner_nearby":
                bottom.setSelectedItemId(R.id.request);
                showPromotionNotificationDialog(source);
                break;
            case "savedsearchavailable":
            case "saved_search_available":
                bottom.setSelectedItemId(R.id.request);
                showSavedSearchNotificationDialog(source);
                break;
            case "whatsappinvite":
            case "whatsapp_invite":
                showWhatsAppInviteNotificationDialog();
                break;
            case "receptionist":
            case "receptionist_call":
            case "receptionistcall":
            case "ai_receptionist":
            case "new_call":
            case "missed_call":
                if (bottom.getMenu().findItem(R.id.receptionist) != null
                        && bottom.getMenu().findItem(R.id.receptionist).isVisible()) {
                    bottom.setSelectedItemId(R.id.receptionist);
                }
                break;
            default:
                break;
        }
    }

    @SuppressWarnings("unchecked")
    private java.util.Map<String, String> notificationPayload(Intent source) {
        Object value = source.getSerializableExtra(MyFirebaseMessagingService.EXTRA_NOTIFICATION_PAYLOAD);
        if (value instanceof java.util.Map) return (java.util.Map<String, String>) value;
        java.util.HashMap<String, String> fallback = new java.util.HashMap<>();
        if (source.getExtras() != null) {
            for (String key : source.getExtras().keySet()) {
                Object item = source.getExtras().get(key);
                if (item instanceof String) fallback.put(key, (String) item);
            }
        }
        return fallback;
    }

    /**
     * Provider-only service-area picker matching iOS AndroidServiceAreaDialog:
     * loads the canonical dictionary, refreshes the profile, saves via the
     * dedicated PUT endpoint, and falls back to the existing full provider
     * profile update only when the endpoint is unavailable.
     */
    private void showServiceAreaPicker() {
        if (serviceAreaSubscription != null && !serviceAreaSubscription.isUnsubscribed()) serviceAreaSubscription.unsubscribe();
        if (serviceAreaProfileSubscription != null && !serviceAreaProfileSubscription.isUnsubscribed()) serviceAreaProfileSubscription.unsubscribe();
        serviceAreaSubscription = unauthorizedApi.getDistanceArea()
                .compose(Rx.applySchedulers())
                .subscribe(areas -> {
                    if (areas == null || areas.isEmpty()) {
                        ApiErrorDialogHelper.show(this, new IllegalStateException(getString(R.string.unknown_error)));
                        return;
                    }
                    serviceAreaProfileSubscription = userService.getProfileFromApi()
                            .compose(Rx.applySchedulers())
                            .subscribe(profile -> presentServiceAreaChoices(areas, profile),
                                    error -> ApiErrorDialogHelper.show(this, error));
                }, error -> ApiErrorDialogHelper.show(this, error));
    }

    private void presentServiceAreaChoices(List<DistanceArea> areas, UserProfile profile) {
        if (isFinishing() || isDestroyed() || profile == null || !profile.isProvider()) return;
        String[] labels = new String[areas.size()];
        int selected = -1;
        for (int i = 0; i < areas.size(); i++) {
            DistanceArea area = areas.get(i);
            labels[i] = area.value == null ? String.valueOf(area.id) : area.value;
            if (area.id == profile.companyBusinessAreaId) selected = i;
        }
        final int currentIndex = selected;
        new AlertDialog.Builder(this)
                .setTitle(R.string.notif_choose_service_area)
                .setSingleChoiceItems(labels, currentIndex, (dialog, which) -> {
                    DistanceArea chosen = areas.get(which);
                    dialog.dismiss();
                    saveServiceArea(profile, chosen);
                })
                .setNegativeButton(R.string.send_cancel, (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void saveServiceArea(UserProfile profile, DistanceArea chosen) {
        if (chosen == null || chosen.id <= 0 || chosen.value == null || chosen.value.trim().isEmpty()) return;
        profileApi.updateServiceArea(new ServiceAreaUpdateRequest(chosen.id, chosen.value))
                .onErrorResumeNext(error -> {
                    if (error instanceof HttpException && ((HttpException) error).code() == 401) {
                        return Observable.error(error);
                    }
                    UpdateUserApiModel base = new UpdateUserApiModel(
                            profile.name, profile.lastName, profile.email, profile.street,
                            profile.number, profile.postalCode, profile.city, profile.countryId, profile.phone);
                    java.util.LinkedHashMap<String, SimpleServiceModel> unique = new java.util.LinkedHashMap<>();
                    if (profile.providedServices != null) {
                        for (pl.mobilemanagement.izarzadca.tabs.orderservice.pages.service.model.ServiceModel service : profile.providedServices) {
                            if (service != null && service.serviceId != null && !service.serviceId.trim().isEmpty()) {
                                unique.put(service.serviceId.trim(), new SimpleServiceModel(service.serviceId.trim()));
                            }
                        }
                    }
                    UpdateProviderApiModel legacy = new UpdateProviderApiModel(
                            base, profile.companyName, profile.nip, profile.companyDescription,
                            chosen.id, new java.util.ArrayList<>(unique.values()));
                    return profileApi.updateProviderUserData(legacy);
                })
                .compose(Rx.applySchedulers())
                .subscribe(ignored -> {
                    serviceAreaProfileSubscription = userService.getProfileFromApi()
                            .compose(Rx.applySchedulers())
                            .subscribe(updated -> {
                                ServiceAreaNotificationHelper.showUpdated(this, chosen.value);
                                pl.mobilemanagement.izarzadca.arrival.ArrivalGeofenceManager.start(getApplicationContext());
                            }, error -> ApiErrorDialogHelper.show(this, error));
                }, error -> ApiErrorDialogHelper.show(this, error));
    }

    @Override
    protected void onDestroy() {
        if (serviceAreaSubscription != null) serviceAreaSubscription.unsubscribe();
        if (serviceAreaProfileSubscription != null) serviceAreaProfileSubscription.unsubscribe();
        super.onDestroy();
    }

    private void showPromotionReminderDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.notif_promo_reminder_title)
                .setMessage(R.string.notif_promo_reminder_body)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void showPromotionNotificationDialog(Intent source) {
        java.util.Map<String, String> data = notificationPayload(source);
        String title = data.get("title");
        if (title == null || title.isEmpty()) title = data.get("partnerName");
        if (title == null || title.isEmpty()) title = getString(R.string.notif_promo_title);
        String body = data.get("body");
        if (body == null || body.isEmpty()) body = data.get("message");
        if (body == null || body.trim().isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle(title == null || title.isEmpty() ? getString(R.string.notif_promo_title) : title)
                .setMessage(body)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void showSavedSearchNotificationDialog(Intent source) {
        java.util.Map<String, String> data = notificationPayload(source);
        String service = data.get("serviceName");
        if (service == null || service.isEmpty()) service = data.get("service");
        if (service == null || service.isEmpty()) service = "ServiceApp";
        String message = data.get("body");
        if (message == null || message.isEmpty()) {
            message = getString(R.string.notif_saved_search_body, service);
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.notif_saved_search_title))
                .setMessage(message)
                .setPositiveButton(R.string.notif_saved_search_order_action, (dialog, which) -> {
                    bottom.setSelectedItemId(R.id.request);
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.notif_prompt_later, (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void showWhatsAppInviteNotificationDialog() {
        WhatsAppInviteCampaign.showPrompt(this);
    }

    public void setToolbarVisibility(boolean visibility) {
        if(visibility) {
            divider.setVisibility(View.VISIBLE);
            if(getSupportActionBar() != null)
                getSupportActionBar().show();
        } else {
            divider.setVisibility(View.GONE);
            if(getSupportActionBar() != null)
                getSupportActionBar().hide();
        }
    }

    private void replaceFragment(Fragment fragment) {
/*        try {
        FragmentManager fragmentManager = getSupportFragmentManager();
        FragmentTransaction transaction = fragmentManager.beginTransaction();
        transaction.replace(R.id.main_frame, fragment);
        transaction.commit();
        } catch (Exception e) {
            Log.e("Problem","Za szybko klikasz");
        }*/

        FragmentManager fragmentManager = getSupportFragmentManager();
        FragmentTransaction transaction = fragmentManager.beginTransaction();
        if (fragment instanceof HomeTabFragment)
            transaction.replace(R.id.main_frame, fragment);
        else
            transaction.replace(R.id.main_frame, fragment, "home");
        transaction.addToBackStack(null);
        try {
            transaction.commit();
        } catch (IllegalStateException e) {
            transaction.commitAllowingStateLoss();
        }
    }

    public boolean hasHomeScreen() {
        List<Apartment> apartments = viewModel.getApartments().getValue();
        return apartments != null && !apartments.isEmpty();
    }

    private Fragment getCurrentFragment() {
        FragmentManager fragmentManager = getSupportFragmentManager();
        return fragmentManager.findFragmentById(R.id.main_frame);
    }

    boolean onAdsClick() {
        Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(accountTypeDataSource.getBannerUrl()));
        startActivity(browserIntent);
        return true;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(SAVED_CURRENT_TAB_POSITION, bottom.getSelectedItemId());
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode == RESULT_OK && requestCode == REQ_SET_DIFFERENT_ADDRESS) {
            Fragment fragment = getCurrentFragment();
            if (fragment instanceof OrderServiceTabFragment) {
                AddressPlace address = DifferentAddressActivity.getAddressFromIntent(data);
                ((OrderServiceTabFragment) fragment).setAddress(address);
            }
        } else if (resultCode == RESULT_OK && requestCode == TAB_TO_SELECT) {
            TabToMove tabToMove = (TabToMove) data.getSerializableExtra(EXTRA_TAB_TO_OPEN);
            if (tabToMove == TabToMove.ORDER_SERVICE)
                bottom.setSelectedItemId(R.id.request);
            else if (tabToMove == TabToMove.MY_ORDERS)
                bottom.setSelectedItemId(R.id.orders);
        }
    }

    @Override
    public void onBackPressed() {
        final boolean isHandled = onBackPressedByTabFragment();
        if (!isHandled) {
            //hotfix: onBackPressed remove last fragment on stack so user see blank screen,
            //fragment stack should be rewritten by navigation jetpack component
            if (getSupportFragmentManager().getBackStackEntryCount() > 1) {
                super.onBackPressed();
            } else {
                finish();
            }
        }
    }

    private boolean onBackPressedByTabFragment() {
        if (selectedTab != null) {
            if (selectedTab instanceof BackHandlerInterface) {
                final BackHandlerInterface backableTabFragment = (BackHandlerInterface) selectedTab;
                return backableTabFragment.onBackPressed();
            }
        }
        return false;
    }
}
