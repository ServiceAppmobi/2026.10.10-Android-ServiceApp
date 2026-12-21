package pl.mobilemanagement.izarzadca.tabs.myservices.detail;

import static android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME;
import static android.provider.CalendarContract.EXTRA_EVENT_END_TIME;
import static android.provider.CalendarContract.Events;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.inject.Inject;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.common.model.api.OrderId;
import pl.mobilemanagement.izarzadca.common.notification.ServiceAppCalendarReminderReceiver;
import pl.mobilemanagement.izarzadca.databinding.OrderDetailsActivityBinding;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.api.ProviderOrdersApi;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.api.model.CompleteOrderDetailsApiModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.api.model.DuringOrderDetailsApiModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.api.model.PendingOrderDetailsApiModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.di.DaggerMyServicesComponent;
import pl.mobilemanagement.izarzadca.tools.api.ApiErrorDialogHelper;
import pl.mobilemanagement.izarzadca.tools.rx.Rx;
import rx.Observable;
import rx.Subscription;
import rx.functions.Action1;

public class OrderDetailsActivity extends AppCompatActivity implements View.OnClickListener {
    private static final String ORDER_ID_KEY = "ORDER_ID";
    private static final String ORDER_TYPE = "ORDER_TYPE";
    private static final int CALENDAR_REQUEST_CODE = 124;

    private final Action1<Throwable> onErrorAction = throwable -> ApiErrorDialogHelper.show(this, throwable);

    @Inject ProviderOrdersApi providerOrdersApi;

    private OrderDetailsActivityBinding binding;
    private Subscription subscription;
    private String pendingCalendarTitle;
    private String pendingCalendarNotes;
    private long pendingCalendarStart;

    public static void start(Context context, String orderId, OrderServiceType orderType) {
        context.startActivity(getIntent(context, orderId, orderType));
    }

    public static Intent getIntent(Context context, String orderId, OrderServiceType orderType) {
        Intent intent = new Intent(context, OrderDetailsActivity.class);
        intent.putExtra(ORDER_ID_KEY, orderId);
        intent.putExtra(ORDER_TYPE, orderType);
        return intent;
    }

    @Override protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DaggerMyServicesComponent.builder().applicationComponent(App.component).build().inject(this);
        binding = OrderDetailsActivityBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        binding.backArrow.setOnClickListener(this);
        requestForDetails();
    }

    private void requestForDetails() {
        OrderServiceType type = (OrderServiceType) getIntent().getSerializableExtra(ORDER_TYPE);
        String orderId = getIntent().getStringExtra(ORDER_ID_KEY);
        subscribeOnOrderDetail(type, new OrderId(orderId));
    }

    private void subscribeOnOrderDetail(OrderServiceType type, OrderId orderId) {
        if (type == OrderServiceType.PENDING) {
            subscription = providerOrdersApi.getPendingOrderDetails(orderId)
                    .compose(applyLoaderWithSchedulers())
                    .subscribe(this::updatePendingOrderDetails, onErrorAction);
        } else if (type == OrderServiceType.DURING) {
            subscription = providerOrdersApi.getDuringOrderDetails(orderId)
                    .compose(applyLoaderWithSchedulers())
                    .subscribe(this::updateDuringOrderDetails, onErrorAction);
        } else {
            subscription = providerOrdersApi.getCompletedOrderDetails(orderId)
                    .compose(applyLoaderWithSchedulers())
                    .subscribe(this::updateCompleteOrderDetails, onErrorAction);
        }
    }

    private void updatePendingOrderDetails(PendingOrderDetailsApiModel order) {
        binding.actionFooter.setVisibility(View.GONE);
        binding.customerGroup.setVisibility(View.GONE);
        binding.descriptionCard.setVisibility(isEmpty(order.issueDescription) ? View.GONE : View.VISIBLE);
        binding.tvIssueDescription.setText(order.issueDescription);
        binding.addressCard.setVisibility(View.GONE);
        updateData(order.startDateTime, order.endDateTime, order.serviceName, null, null);
    }

    private void updateCompleteOrderDetails(CompleteOrderDetailsApiModel order) {
        binding.actionFooter.setVisibility(View.GONE);
        binding.customerGroup.setVisibility(View.GONE);
        binding.descriptionCard.setVisibility(View.GONE);
        binding.addressCard.setVisibility(View.GONE);
        updateData(order.closedDateTime, order.closedDateTime, order.serviceName, null, null);
    }

    private void updateDuringOrderDetails(DuringOrderDetailsApiModel order) {
        binding.actionFooter.setVisibility(View.VISIBLE);
        binding.customerGroup.setVisibility(View.VISIBLE);
        updateData(order.startDateTime, order.endDateTime, order.serviceName, order.getFullName(), order.phone);

        binding.tvIssueDescription.setText(order.issueDescription);
        binding.descriptionCard.setVisibility(isEmpty(order.issueDescription) ? View.GONE : View.VISIBLE);

        String address = order.getAddress();
        binding.tvAddress.setText(address);
        binding.addressCard.setVisibility(isEmpty(address) ? View.GONE : View.VISIBLE);

        binding.tvCustomerEmail.setText(order.getEmail());
        binding.tvCustomerEmail.setVisibility(isEmpty(order.getEmail()) ? View.GONE : View.VISIBLE);

        boolean hasPhone = !isEmpty(order.phone);
        binding.tvCustomerPhone.setVisibility(hasPhone ? View.VISIBLE : View.GONE);
        binding.contactActionsRow.setVisibility(hasPhone ? View.VISIBLE : View.GONE);
        binding.btnWhatsApp.setOnClickListener(v -> openWhatsApp(order.phone));
        binding.btnCallToCustomer.setOnClickListener(v -> callToCustomer(order.phone));
        binding.btnSaveInCalendar.setOnClickListener(v -> saveOrderInCalendar(order));

        boolean hasCoordinates = order.getLatitude() != 0d || order.getLongitude() != 0d;
        binding.btnShowRoute.setVisibility(hasCoordinates || !isEmpty(address) ? View.VISIBLE : View.GONE);
        binding.btnShowRoute.setOnClickListener(v -> showRoute(order));
    }

    private final SimpleDateFormat simpleDateFormat =
            new SimpleDateFormat("dd/MM/yy hh:mm a", Locale.getDefault());

    private void updateData(Date start, Date end, String serviceName, String name, String phone) {
        binding.category.setText(serviceName);
        binding.etFromDate.setText(start == null ? "—" : simpleDateFormat.format(start));
        binding.etToDate.setText(end == null ? "—" : simpleDateFormat.format(end));
        binding.tvCustomerName.setText(isEmpty(name) ? "—" : name);
        binding.tvCustomerPhone.setText(isEmpty(phone) ? "—" : phone);
    }

    private void saveOrderInCalendar(DuringOrderDetailsApiModel order) {
        String title = isEmpty(order.serviceName) ? getString(R.string.details_of_the_order) : order.serviceName;
        List<String> notes = new ArrayList<>();
        addIfPresent(notes, order.getFullName());
        addIfPresent(notes, order.phone);
        addIfPresent(notes, order.getEmail());
        addIfPresent(notes, order.issueDescription);
        saveInCalendar(title, joinLines(notes), order.getAddress(), order.startDateTime, order.endDateTime);
    }

    private void showRoute(DuringOrderDetailsApiModel order) {
        Uri destination = (order.getLatitude() != 0d && order.getLongitude() != 0d)
                ? Uri.parse("google.navigation:q=" + order.getLatitude() + "," + order.getLongitude())
                : Uri.parse("geo:0,0?q=" + Uri.encode(order.getAddress()));
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, destination));
        } catch (Exception ignored) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(order.getAddress()))));
            } catch (Exception unavailable) {
                Toast.makeText(this, R.string.order_action_unavailable, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void openWhatsApp(String phone) {
        if (isEmpty(phone)) return;
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.startsWith("00")) digits = digits.substring(2);
        if (digits.isEmpty()) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + digits)));
        } catch (Exception ignored) {
            Toast.makeText(this, R.string.order_action_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void callToCustomer(String phone) {
        if (isEmpty(phone)) return;
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone, "+"))));
        } catch (Exception ignored) {
            Toast.makeText(this, R.string.order_action_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void addIfPresent(List<String> values, String value) {
        if (!isEmpty(value)) values.add(value.trim());
    }

    private String joinLines(List<String> values) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (result.length() > 0) result.append("\n");
            result.append(value);
        }
        return result.toString();
    }

    private boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private void saveInCalendar(String title, String description, String location, Date start, Date end) {
        long startMillis = (start == null ? new Date() : start).getTime();
        long endMillis = (end == null ? new Date(startMillis) : end).getTime();
        pendingCalendarTitle = title;
        pendingCalendarNotes = description;
        pendingCalendarStart = startMillis;
        Intent intent = new Intent(Intent.ACTION_INSERT)
                .setData(Events.CONTENT_URI)
                .putExtra(EXTRA_EVENT_BEGIN_TIME, startMillis)
                .putExtra(EXTRA_EVENT_END_TIME, endMillis)
                .putExtra(Events.TITLE, title)
                .putExtra(Events.DESCRIPTION, description)
                .putExtra(Events.EVENT_LOCATION, location)
                .putExtra(Events.AVAILABILITY, Events.AVAILABILITY_BUSY);
        startActivityForResult(intent, CALENDAR_REQUEST_CODE);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CALENDAR_REQUEST_CODE && resultCode == RESULT_OK
                && pendingCalendarStart > System.currentTimeMillis()) {
            ServiceAppCalendarReminderReceiver.schedule(getApplicationContext(),
                    pendingCalendarTitle, pendingCalendarNotes, pendingCalendarStart,
                    getIntent().getStringExtra(ORDER_ID_KEY));
        }
        if (requestCode == CALENDAR_REQUEST_CODE) {
            pendingCalendarTitle = null;
            pendingCalendarNotes = null;
            pendingCalendarStart = 0L;
        }
    }

    public <T> Observable.Transformer<T, T> applyLoaderWithSchedulers() {
        return observable -> observable.compose(Rx.applySchedulers())
                .doOnSubscribe(this::showLoaderView)
                .doOnCompleted(this::hideLoaderView);
    }

    private void hideLoaderView() {
        binding.progressBar.setVisibility(View.GONE);
        binding.contentScroll.setVisibility(View.VISIBLE);
    }

    private void showLoaderView() {
        binding.progressBar.setVisibility(View.VISIBLE);
        binding.contentScroll.setVisibility(View.GONE);
        binding.actionFooter.setVisibility(View.GONE);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        finish();
        return true;
    }

    @Override public void onClick(View view) {
        if (view == binding.backArrow) finish();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        Rx.safeUnsubscribe(subscription);
    }
}
