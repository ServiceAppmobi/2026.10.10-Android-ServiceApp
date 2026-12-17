package pl.mobilemanagement.izarzadca.tabs.profile.community.tabs;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import org.jetbrains.annotations.NotNull;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.inject.Inject;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.common.model.api.Order;
import pl.mobilemanagement.izarzadca.common.viewpager.TitledTabFragment;
import pl.mobilemanagement.izarzadca.databinding.BillsSummaryFrameBinding;
import pl.mobilemanagement.izarzadca.tabs.myorders.tabs.accepted.view.CloseOrderClickListener;
import pl.mobilemanagement.izarzadca.tabs.profile.community.api.CommunityApi;
import pl.mobilemanagement.izarzadca.tabs.profile.community.di.DaggerMyCommunityComponent;
import pl.mobilemanagement.izarzadca.tabs.profile.community.model.FinanceChart;
import pl.mobilemanagement.izarzadca.tabs.profile.community.model.FinanceFormat;
import pl.mobilemanagement.izarzadca.tabs.profile.community.model.Finances;
import rx.Observable;
import rx.Subscription;
import rx.schedulers.Schedulers;

/**
 * Created by katak on 10.01.2017.
 *
 * Balance tab: apartment balance, last advance payment and the
 * advance payments list, all from Finance/GetFinances.
 */

public class BillsSummary extends TitledTabFragment implements CloseOrderClickListener {

    @Inject
    CommunityApi communityApi;


    TextView serviceDetailsPay;
    TextView TcreateDate;
    TextView TpaymentDate;
    TextView TserviceDetailsB;
    LinearLayout billsSummaryContent;
    TableLayout advancePaymentsTable;
    LinearLayout chartCard;

    // Finances chart state (Meters parity): monthly bars over the
    // last 3/6/12 months, Advance/Payments toggle, tapped bar
    // detail. Kept across refetches; selection resets when the
    // period or mode changes.
    private Finances lastFinances;
    private int chartMonths = 6;
    private boolean chartAdvance = true;
    private int chartSelectedBar = -1;

    private Subscription fetchSubscription;

    @Override
    public int getTitleResource() {
        return R.string.tab_my_ballance;
    }

    @Override
    public void onCloseOrderClick(Order order) {
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        DaggerMyCommunityComponent.builder()
                .applicationComponent(App.component)
                .build()
                .inject(this);
    }

    @Override
    public void onResume() {
        Log.i("BillsSummary", "onResume");
        super.onResume();
        fetchSubscription = getFinances().subscribe();
    }

    @Override
    public void onPause() {
        if (fetchSubscription != null && !fetchSubscription.isUnsubscribed()) {
            fetchSubscription.unsubscribe();
        }
        super.onPause();
    }

    public Observable<Finances> getFinances() {
        return communityApi.getFinances()
                .doOnNext(this::setData)
                .doOnError(this::showConnectionError)
                .onErrorResumeNext(throwable -> Observable.empty())
                .subscribeOn(Schedulers.io());
    }

    private void setData(Finances finances) {
        Log.i("BillsSummary", "setData");

        Handler txtsettext = new Handler(Looper.getMainLooper());
        txtsettext.post(() -> {
            if (serviceDetailsPay == null || TcreateDate == null
                    || TpaymentDate == null || TserviceDetailsB == null) {
                return;
            }

            serviceDetailsPay.setText(FinanceFormat.formattedBalance(finances));
            boolean negative = finances != null && finances.balanceAmount != null
                    && finances.balanceAmount < 0;
            serviceDetailsPay.setTextColor(negative
                    ? Color.RED
                    : ContextCompat.getColor(serviceDetailsPay.getContext(), R.color.light_blue));

            List<Finances.AdvancePayment> advancePayments = finances != null
                    && finances.advancePayments != null
                    ? finances.advancePayments
                    : Collections.emptyList();

            // The last-payment card keeps showing the last advance;
            // without a lastRent summary it falls back to the newest
            // advance payment (the list is newest first).
            if (finances != null && finances.lastRent != null) {
                TcreateDate.setText(FinanceFormat.formatDate(finances.lastRent.createDate));
                TpaymentDate.setText(FinanceFormat.formatDate(finances.lastRent.paymentDate));
                TserviceDetailsB.setText(FinanceFormat.formatPreformattedAmount(
                        finances.lastRent.amount,
                        finances.currency, finances.effectiveCountry()));
            } else if (!advancePayments.isEmpty() && advancePayments.get(0) != null) {
                Finances.AdvancePayment lastAdvance = advancePayments.get(0);
                TcreateDate.setText(FinanceFormat.formatDate(lastAdvance.issuedDate));
                TpaymentDate.setText(FinanceFormat.formatDate(lastAdvance.paymentDate));
                TserviceDetailsB.setText(FinanceFormat.formatApartmentAmount(
                        lastAdvance.amount, lastAdvance.currency,
                        finances.currency, finances.effectiveCountry()));
            } else {
                TcreateDate.setText("-");
                TpaymentDate.setText("-");
                TserviceDetailsB.setText("-");
            }

            lastFinances = finances;
            setChart();
            setAdvancePayments(advancePayments,
                    finances != null ? finances.currency : null,
                    finances != null ? finances.effectiveCountry() : null);
        });
    }

    // Monthly Finances chart below the balance cards and above
    // the Advance list, mirroring the Meters chart: 3/6/12 MO
    // period pills, an Advance/Payments toggle, one bar per
    // calendar month (value above, month below, values hidden at
    // 12 MO), and a tap-a-bar detail box. Data and currency come
    // from the same Finance/GetFinances payload as the cards and
    // the list, which stay unchanged.
    private void setChart() {
        if (billsSummaryContent == null) {
            return;
        }
        if (chartCard != null) {
            billsSummaryContent.removeView(chartCard);
            chartCard = null;
        }

        android.content.Context context = billsSummaryContent.getContext();
        String currency = lastFinances != null ? lastFinances.currency : null;
        String country = lastFinances != null ? lastFinances.effectiveCountry() : null;
        List<FinanceChart.Month> months =
                FinanceChart.monthly(lastFinances, chartAdvance, chartMonths);
        if (chartSelectedBar >= months.size()) {
            chartSelectedBar = -1;
        }

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.shape_blue_stroke_rounded);
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                dp(300), LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.gravity = Gravity.CENTER_HORIZONTAL;
        cardParams.topMargin = dp(16);
        card.setLayoutParams(cardParams);

        // Title row, with the apartment currency as the badge.
        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = chartLabel(context.getString(R.string.bills_chart_title),
                16, true, R.color.dark_blue);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        String currencyLabel = FinanceFormat.currencyLabel(currency, country);
        if (!currencyLabel.isEmpty()) {
            titleRow.addView(chartLabel(currencyLabel, 13, true, R.color.dark_blue));
        }
        card.addView(titleRow);

        // 3/6/12 MO period pills.
        LinearLayout periods = new LinearLayout(context);
        periods.setOrientation(LinearLayout.HORIZONTAL);
        for (final int period : new int[]{3, 6, 12}) {
            TextView pill = chartPill(context.getString(
                    R.string.bills_chart_months, period), chartMonths == period);
            pill.setOnClickListener(view -> {
                chartMonths = period;
                chartSelectedBar = -1;
                setChart();
                // Re-adding the chart puts it after the Advance
                // list; rebuild the list so it stays below.
                refreshAdvanceList();
            });
            periods.addView(pill, pillParams());
        }
        card.addView(periods, rowParams(12));

        // Advance/Payments toggle.
        LinearLayout modes = new LinearLayout(context);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        TextView advancePill = chartPill(
                context.getString(R.string.bills_chart_advance), chartAdvance);
        advancePill.setOnClickListener(view -> {
            chartAdvance = true;
            chartSelectedBar = -1;
            setChart();
            refreshAdvanceList();
        });
        modes.addView(advancePill, pillParams());
        TextView paymentsPill = chartPill(
                context.getString(R.string.tab_my_payments), !chartAdvance);
        paymentsPill.setOnClickListener(view -> {
            chartAdvance = false;
            chartSelectedBar = -1;
            setChart();
            refreshAdvanceList();
        });
        modes.addView(paymentsPill, pillParams());
        card.addView(modes, rowParams(8));

        // Monthly bars.
        double maxValue = 0;
        int totalCount = 0;
        for (FinanceChart.Month month : months) {
            maxValue = Math.max(maxValue, Math.abs(month.total));
            totalCount += month.count;
        }
        LinearLayout bars = new LinearLayout(context);
        bars.setOrientation(LinearLayout.HORIZONTAL);
        bars.setGravity(Gravity.BOTTOM);
        SimpleDateFormat monthFormat =
                new SimpleDateFormat("MMM", Locale.getDefault());
        for (int i = 0; i < months.size(); i++) {
            final int index = i;
            FinanceChart.Month month = months.get(i);
            boolean selected = chartSelectedBar == index;

            LinearLayout column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            column.setClickable(true);
            column.setFocusable(true);

            String valueText = chartMonths == 12 ? ""
                    : compactAmount(month.total, currency, country);
            TextView valueLabel = chartLabel(valueText, 10, true,
                    selected ? R.color.dark_blue : R.color.dark_silver);
            valueLabel.setGravity(Gravity.CENTER);
            valueLabel.setSingleLine(true);
            column.addView(valueLabel, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(14)));

            View bar = new View(context);
            GradientDrawable barBackground = new GradientDrawable();
            barBackground.setCornerRadius(dp(6));
            barBackground.setColor(selected
                    ? ContextCompat.getColor(context, R.color.light_blue)
                    : Color.parseColor("#cc01b3eb"));
            bar.setBackground(barBackground);
            int barHeight = month.total == 0 || maxValue == 0
                    ? dp(4)
                    : Math.max(dp(8),
                            (int) (Math.abs(month.total) / maxValue * dp(104)));
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, barHeight);
            int spacing = chartMonths == 12 ? dp(2) : dp(4);
            barParams.leftMargin = spacing;
            barParams.rightMargin = spacing;
            column.addView(bar, barParams);

            Calendar calendar = Calendar.getInstance();
            calendar.set(Calendar.YEAR, month.year);
            calendar.set(Calendar.MONTH, month.month - 1);
            calendar.set(Calendar.DAY_OF_MONTH, 1);
            String monthText = monthFormat.format(calendar.getTime());
            TextView monthLabel = chartLabel(monthText,
                    chartMonths == 12 ? 8 : 10, true,
                    selected ? R.color.dark_blue : R.color.dark_silver);
            monthLabel.setGravity(Gravity.CENTER);
            monthLabel.setSingleLine(true);
            column.addView(monthLabel, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));

            column.setContentDescription(monthText + " " + month.year + ": "
                    + FinanceFormat.formatAmount(month.total, currency, country));
            column.setOnClickListener(view -> {
                chartSelectedBar = selected ? -1 : index;
                setChart();
                refreshAdvanceList();
            });
            bars.addView(column, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        }
        card.addView(bars, rowParams(12, dp(150)));

        // Tapped-bar detail, or the tap hint / empty state.
        if (chartSelectedBar >= 0) {
            FinanceChart.Month month = months.get(chartSelectedBar);
            Calendar calendar = Calendar.getInstance();
            calendar.set(Calendar.YEAR, month.year);
            calendar.set(Calendar.MONTH, month.month - 1);
            calendar.set(Calendar.DAY_OF_MONTH, 1);
            String monthName = new SimpleDateFormat("MMMM yyyy", Locale.getDefault())
                    .format(calendar.getTime());
            LinearLayout detail = new LinearLayout(context);
            detail.setOrientation(LinearLayout.VERTICAL);
            detail.setBackgroundResource(R.drawable.shape_gray_rounded);
            detail.setPadding(dp(8), dp(8), dp(8), dp(8));
            detail.addView(chartLabel(monthName + " · "
                    + FinanceFormat.formatAmount(month.total, currency, country),
                    13, true, R.color.dark_blue));
            detail.addView(chartLabel(context.getString(chartAdvance
                            ? R.string.tab_my_payments
                            : R.string.bills_chart_advance)
                    + ": " + FinanceFormat.formatAmount(
                            month.otherTotal, currency, country)
                    + " (" + month.otherCount + ")",
                    12, false, R.color.dark_silver));
            detail.addView(chartLabel(
                    context.getString(R.string.bills_chart_tap_again),
                    11, false, R.color.dark_silver));
            card.addView(detail, rowParams(12));
        } else {
            TextView hint = chartLabel(context.getString(totalCount == 0
                            ? R.string.bills_chart_empty
                            : R.string.bills_chart_tap_hint),
                    11, false, R.color.dark_silver);
            hint.setGravity(Gravity.CENTER);
            card.addView(hint, rowParams(12));
        }

        chartCard = card;
        billsSummaryContent.addView(card);
    }

    // The Advance list always sits below the chart; rebuilding it
    // after a chart rebuild restores that order.
    private void refreshAdvanceList() {
        setAdvancePayments(lastFinances != null
                        && lastFinances.advancePayments != null
                        ? lastFinances.advancePayments
                        : Collections.emptyList(),
                lastFinances != null ? lastFinances.currency : null,
                lastFinances != null ? lastFinances.effectiveCountry() : null);
    }

    private int dp(int value) {
        float density = billsSummaryContent.getResources()
                .getDisplayMetrics().density;
        return (int) (value * density);
    }

    private LinearLayout.LayoutParams rowParams(int topMarginDp) {
        return rowParams(topMarginDp, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams rowParams(int topMarginDp, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, height);
        params.topMargin = dp(topMarginDp);
        return params;
    }

    private LinearLayout.LayoutParams pillParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        params.leftMargin = dp(2);
        params.rightMargin = dp(2);
        return params;
    }

    private TextView chartPill(String text, boolean selected) {
        android.content.Context context = billsSummaryContent.getContext();
        TextView pill = chartLabel(text, 12, true,
                selected ? R.color.white : R.color.dark_blue);
        pill.setGravity(Gravity.CENTER);
        pill.setSingleLine(true);
        pill.setPadding(dp(4), dp(6), dp(4), dp(6));
        pill.setBackgroundResource(selected
                ? R.drawable.shape_blue_rounded
                : R.drawable.shape_gray_rounded);
        pill.setClickable(true);
        pill.setFocusable(true);
        return pill;
    }

    private TextView chartLabel(String text, int textSizeSp, boolean bold,
                                int colorResource) {
        android.content.Context context = billsSummaryContent.getContext();
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextSize(textSizeSp);
        if (bold) {
            label.setTypeface(Typeface.DEFAULT_BOLD);
        }
        label.setTextColor(ContextCompat.getColor(context, colorResource));
        return label;
    }

    // Bar-top value: rounded amount with the apartment currency
    // label, so it fits a narrow column; the detail box shows the
    // exact amount.
    private String compactAmount(double total, String currency, String country) {
        String label = FinanceFormat.currencyLabel(currency, country);
        String value = String.format(Locale.US, "%.0f", total);
        return label.isEmpty() ? value : value + " " + label;
    }

    // Generated Advance Pay for the apartment: every advance
    // payment as a row below the balance cards, in the table_row
    // styling the Payments tab already uses. Left cell: payment
    // date, issued date and status; right cell: amount in the
    // apartment currency. An empty list shows an empty-state row
    // under the same header instead of disappearing.
    private void setAdvancePayments(List<Finances.AdvancePayment> advancePayments,
                                    String apartmentCurrency, String country) {
        if (billsSummaryContent == null) {
            return;
        }
        if (advancePaymentsTable != null) {
            billsSummaryContent.removeView(advancePaymentsTable);
            advancePaymentsTable = null;
        }

        TableLayout table = new TableLayout(billsSummaryContent.getContext());
        float density = billsSummaryContent.getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                (int) (300 * density), LinearLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        params.topMargin = (int) (16 * density);
        table.setLayoutParams(params);

        table.addView(advanceRow(
                billsSummaryContent.getContext()
                        .getString(R.string.bills_advance_payments), ""));

        boolean hasAdvancePayment = false;
        for (Finances.AdvancePayment advancePayment : advancePayments) {
            if (advancePayment == null) {
                continue;
            }
            hasAdvancePayment = true;
            table.addView(advanceRow(
                    FinanceFormat.formatAdvanceRowText(advancePayment,
                            billsSummaryContent.getContext()
                                    .getString(R.string.bills_advance_issued),
                            billsSummaryContent.getContext()
                                    .getString(R.string.bills_advance_status)),
                    FinanceFormat.formatApartmentAmount(
                            advancePayment.amount, advancePayment.currency,
                            apartmentCurrency, country)));
        }
        if (!hasAdvancePayment) {
            table.addView(advanceRow(
                    billsSummaryContent.getContext()
                            .getString(R.string.bills_advance_empty), ""));
        }

        advancePaymentsTable = table;
        billsSummaryContent.addView(table);
    }


    private TableRow advanceRow(String leftText, String rightText) {
        TableRow row = (TableRow) View.inflate(
                billsSummaryContent.getContext(), R.layout.table_row, null);
        TextView rowOne = row.findViewById(R.id.row_one);
        TextView rowTwo = row.findViewById(R.id.row_two);
        if (rowOne != null) {
            rowOne.setText(leftText);
        }
        if (rowTwo != null) {
            rowTwo.setText(rightText);
        }
        return row;
    }

    public void showConnectionError(Throwable message) {
        Log.e("BillsSummary", "showConnectionError");
        Log.e("BillsSummary", String.valueOf(message));
        new Handler(Looper.getMainLooper()).post(() -> {
            if (serviceDetailsPay != null) {
                serviceDetailsPay.setText("Wystąpił błąd połączenia");
            }
        });
    }

    @Override
    public void onViewCreated(@NotNull View view, @Nullable Bundle savedInstanceState) {
        Log.i("BillsSummary", "onViewCreated");
        super.onViewCreated(view, savedInstanceState);

        BillsSummaryFrameBinding binding = BillsSummaryFrameBinding.bind(view);
        serviceDetailsPay = binding.serviceDetailsA;
        TcreateDate = binding.biillsSummary1;
        TpaymentDate = binding.biillsSummary2;
        TserviceDetailsB = binding.serviceDetailsB;
        billsSummaryContent = binding.billsSummaryContent;
    }


    @Override
    protected int getLayout() {
        return R.layout.bills_summary_frame;
    }
}
