package pl.mobilemanagement.izarzadca.tabs.profile.community.tabs;

import android.graphics.Color;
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

import java.util.Collections;
import java.util.List;

import javax.inject.Inject;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.common.model.api.Order;
import pl.mobilemanagement.izarzadca.common.viewpager.TitledTabFragment;
import pl.mobilemanagement.izarzadca.databinding.BillsSummaryFrameBinding;
import pl.mobilemanagement.izarzadca.tabs.myorders.tabs.accepted.view.CloseOrderClickListener;
import pl.mobilemanagement.izarzadca.tabs.profile.community.api.CommunityApi;
import pl.mobilemanagement.izarzadca.tabs.profile.community.di.DaggerMyCommunityComponent;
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
                        finances.currency, finances.country));
            } else if (!advancePayments.isEmpty() && advancePayments.get(0) != null) {
                Finances.AdvancePayment lastAdvance = advancePayments.get(0);
                TcreateDate.setText(FinanceFormat.formatDate(lastAdvance.issuedDate));
                TpaymentDate.setText(FinanceFormat.formatDate(lastAdvance.paymentDate));
                TserviceDetailsB.setText(FinanceFormat.formatApartmentAmount(
                        lastAdvance.amount, lastAdvance.currency,
                        finances.currency, finances.country));
            } else {
                TcreateDate.setText("-");
                TpaymentDate.setText("-");
                TserviceDetailsB.setText("-");
            }

            setAdvancePayments(advancePayments,
                    finances != null ? finances.currency : null,
                    finances != null ? finances.country : null);
        });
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
