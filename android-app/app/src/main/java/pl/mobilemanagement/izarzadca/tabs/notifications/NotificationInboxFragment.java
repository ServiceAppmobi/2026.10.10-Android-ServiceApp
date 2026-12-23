package pl.mobilemanagement.izarzadca.tabs.notifications;

import android.content.Intent;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.common.notification.api.NotificationApi;
import pl.mobilemanagement.izarzadca.common.notification.api.NotificationInboxItem;
import pl.mobilemanagement.izarzadca.common.notification.api.NotificationInboxResponse;
import rx.Subscription;
import rx.android.schedulers.AndroidSchedulers;
import rx.schedulers.Schedulers;

public final class NotificationInboxFragment extends Fragment {
    private static final int BLUE = Color.rgb(28, 91, 166);
    private static final int DARK_BLUE = Color.rgb(18, 48, 91);
    private static final int MUTED = Color.rgb(91, 108, 130);

    private NotificationApi api;
    private LinearLayout list;
    private TextView unreadSummary;
    private ProgressBar progress;
    private Subscription request;

    @Nullable
    @Override
    public View onCreateView(@NonNull android.view.LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        api = App.component.provideNotificationApi();

        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(247, 250, 255));
        root.setPadding(dp(16), dp(14), dp(16), dp(12));

        TextView heading = new TextView(requireContext());
        heading.setText(getString(pl.mobilemanagement.izarzadca.R.string.notifications_title));
        heading.setTextColor(DARK_BLUE);
        heading.setTextSize(22);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        unreadSummary = new TextView(requireContext());
        unreadSummary.setTextColor(BLUE);
        unreadSummary.setTextSize(13);
        unreadSummary.setPadding(0, dp(5), 0, dp(12));
        root.addView(unreadSummary);

        progress = new ProgressBar(requireContext());
        progress.setIndeterminate(true);
        root.addView(progress, new LinearLayout.LayoutParams(dp(32), dp(32)));

        ScrollView scroll = new ScrollView(requireContext());
        scroll.setFillViewport(true);
        list = new LinearLayout(requireContext());
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        loadInbox();
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (list != null) loadInbox();
    }

    @Override
    public void onDestroyView() {
        if (request != null && !request.isUnsubscribed()) request.unsubscribe();
        list = null;
        unreadSummary = null;
        progress = null;
        super.onDestroyView();
    }

    private void loadInbox() {
        if (api == null || list == null) return;
        if (progress != null) progress.setVisibility(View.VISIBLE);
        if (unreadSummary != null) unreadSummary.setText("");
        if (request != null && !request.isUnsubscribed()) request.unsubscribe();

        request = api.getInbox(1, 50)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(this::renderInbox, error -> {
                    if (progress != null) progress.setVisibility(View.GONE);
                    if (isAdded()) Toast.makeText(requireContext(),
                            getString(pl.mobilemanagement.izarzadca.R.string.notifications_load_error),
                            Toast.LENGTH_LONG).show();
                });
    }

    private void renderInbox(NotificationInboxResponse response) {
        if (list == null || !isAdded()) return;
        if (progress != null) progress.setVisibility(View.GONE);
        unreadSummary.setText(getString(pl.mobilemanagement.izarzadca.R.string.notifications_unread_count,
                response.unreadCount));
        list.removeAllViews();

        if (response.items == null || response.items.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText(getString(pl.mobilemanagement.izarzadca.R.string.notifications_empty));
            empty.setTextColor(MUTED);
            empty.setTextSize(15);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(12), dp(40), dp(12), dp(40));
            list.addView(empty);
            return;
        }

        for (NotificationInboxItem item : response.items) {
            list.addView(createNotificationCard(item));
        }
    }

    private View createNotificationCard(NotificationInboxItem item) {
        LinearLayout card = new LinearLayout(requireContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable background = new GradientDrawable();
        background.setColor(item.isRead ? Color.WHITE : Color.rgb(239, 246, 255));
        background.setCornerRadius(dp(16));
        background.setStroke(dp(1), item.isRead ? Color.rgb(225, 233, 244) : Color.rgb(183, 210, 245));
        card.setBackground(background);
        card.setClickable(true);
        card.setFocusable(true);

        TextView title = new TextView(requireContext());
        title.setText(item.title == null ? "" : item.title);
        title.setTextColor(DARK_BLUE);
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(title);

        TextView message = new TextView(requireContext());
        message.setText(item.message == null ? "" : item.message);
        message.setTextColor(Color.rgb(55, 72, 96));
        message.setTextSize(14);
        message.setPadding(0, dp(7), 0, dp(8));
        card.addView(message);

        TextView state = new TextView(requireContext());
        state.setText(item.isRead
                ? getString(pl.mobilemanagement.izarzadca.R.string.notifications_read)
                : getString(pl.mobilemanagement.izarzadca.R.string.notifications_unread));
        state.setTextColor(item.isRead ? MUTED : BLUE);
        state.setTextSize(12);
        card.addView(state);

        card.setOnClickListener(v -> {
            if (item.isRead || item.id == null || item.id.isEmpty()) {
                openDeepLink(item.deepLink);
                return;
            }
            api.markRead(item.id)
                    .subscribeOn(Schedulers.io())
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(ignored -> {
                        loadInbox();
                        openDeepLink(item.deepLink);
                    }, error -> Toast.makeText(requireContext(),
                            getString(pl.mobilemanagement.izarzadca.R.string.notifications_read_error),
                            Toast.LENGTH_SHORT).show(), () -> {
                        loadInbox();
                        openDeepLink(item.deepLink);
                    });
        });

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(10);
        card.setLayoutParams(params);
        return card;
    }

    private void openDeepLink(String value) {
        if (value == null || value.trim().isEmpty() || !isAdded()) return;
        Uri uri = Uri.parse(value.trim());
        String scheme = uri.getScheme();
        if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
