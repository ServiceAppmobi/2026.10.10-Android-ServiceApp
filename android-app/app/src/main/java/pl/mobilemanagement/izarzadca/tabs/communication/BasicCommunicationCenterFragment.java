package pl.mobilemanagement.izarzadca.tabs.communication;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.card.MaterialCardView;

import pl.mobilemanagement.izarzadca.R;

/** Basic-tier communication hub. Styled with the app's Poppins family and blue Material palette. */
public class BasicCommunicationCenterFragment extends Fragment {

    private static final int BLUE = Color.rgb(6, 75, 238);
    private static final int INK = Color.rgb(13, 28, 59);
    private static final int MUTED = Color.rgb(69, 85, 123);
    private static final int BACKGROUND = Color.rgb(248, 248, 254);

    private final String[][] modules = {
        {"Ogłoszenia", "Publikuj informacje dla mieszkańców", "01"},
        {"Wysyłanie wiadomości", "InApp, e-mail, SMS i WhatsApp", "02"},
        {"Dokumenty wspólnoty", "Udostępniaj regulaminy i pliki", "03"},
        {"Historia komunikacji", "Sprawdzaj status wysyłek", "04"},
        {"Zgłoszenia mieszkańców", "Odpowiadaj i aktualizuj statusy", "05"},
        {"Samoobsługa mieszkańca", "Kieruj do właściwych funkcji aplikacji", "06"}
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull android.view.LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        ScrollView scroll = new ScrollView(requireContext());
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);

        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        int side = dp(18);
        content.setPadding(side, dp(22), side, dp(28));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView heading = text("Komunikacja z mieszkańcami", 20, INK, true);
        content.addView(heading, matchWrap());
        TextView subtitle = text("Podstawowe narzędzia Zarządcy dostępne w pakiecie Basic.", 13, MUTED, false);
        LinearLayout.LayoutParams subtitleParams = matchWrap();
        subtitleParams.topMargin = dp(6);
        subtitleParams.bottomMargin = dp(18);
        content.addView(subtitle, subtitleParams);

        for (String[] module : modules) {
            MaterialCardView card = new MaterialCardView(requireContext());
            card.setCardBackgroundColor(Color.WHITE);
            card.setRadius(dp(18));
            card.setCardElevation(dp(2));
            card.setStrokeWidth(dp(1));
            card.setStrokeColor(Color.rgb(226, 231, 244));

            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(15), dp(16), dp(15));

            TextView number = text(module[2], 12, BLUE, true);
            number.setGravity(Gravity.CENTER);
            row.addView(number, new LinearLayout.LayoutParams(dp(34), dp(34)));

            LinearLayout labels = new LinearLayout(requireContext());
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.setPadding(dp(13), 0, 0, 0);
            TextView title = text(module[0], 14, INK, true);
            TextView detail = text(module[1], 12, MUTED, false);
            labels.addView(title, matchWrap());
            LinearLayout.LayoutParams detailParams = matchWrap();
            detailParams.topMargin = dp(3);
            labels.addView(detail, detailParams);
            row.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            card.addView(row);
            LinearLayout.LayoutParams cardParams = matchWrap();
            cardParams.bottomMargin = dp(12);
            content.addView(card, cardParams);
        }
        return scroll;
    }

    private TextView text(String value, int size, int color, boolean medium) {
        TextView view = new TextView(requireContext());
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        Typeface typeface = ResourcesCompat.getFont(requireContext(),
                medium ? R.font.poppins_medium : R.font.poppins_regular);
        if (typeface != null) view.setTypeface(typeface);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setIncludeFontPadding(false);
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
