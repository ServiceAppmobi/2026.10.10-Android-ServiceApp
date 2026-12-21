package pl.mobilemanagement.izarzadca.common.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;

import java.util.List;

import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.common.model.api.DistanceArea;

/**
 * Branded service-area picker matching the iOS ServiceAreaPickerModalViewController.
 * Keeps selection and persistence in the caller; this class only presents the UI.
 */
public final class ServiceAreaPickerDialog {
    private static final int BLUE = Color.rgb(63, 156, 255);
    private static final int TEXT = Color.rgb(51, 50, 58);
    private static final int MUTED = Color.rgb(147, 156, 176);
    private static final int LINE = Color.rgb(226, 226, 226);
    private static final int SELECTED_BG = Color.rgb(230, 240, 254);

    public interface OnAreaSelected {
        void onSelected(@NonNull DistanceArea area);
    }

    private ServiceAreaPickerDialog() { }

    public static void show(@NonNull Activity activity,
                            @NonNull List<DistanceArea> areas,
                            long selectedId,
                            @NonNull OnAreaSelected onSelected) {
        show(activity, areas, selectedId, onSelected, () -> { });
    }

    public static void show(@NonNull Activity activity,
                            @NonNull List<DistanceArea> areas,
                            long selectedId,
                            @NonNull OnAreaSelected onSelected,
                            @NonNull Runnable onCancelled) {
        if (activity.isFinishing() || activity.isDestroyed() || areas.isEmpty()) return;

        final boolean[] selectionMade = {false};
        Dialog dialog = new Dialog(activity);
        dialog.setOnDismissListener(ignored -> {
            if (!selectionMade[0]) onCancelled.run();
        });
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(Color.WHITE, dp(activity, 16), Color.TRANSPARENT, 0));
        card.setElevation(dp(activity, 8));
        card.setClipToPadding(false);
        card.setClipChildren(false);

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 14), dp(activity, 12));

        ImageView pin = new ImageView(activity);
        pin.setImageResource(android.R.drawable.ic_menu_mylocation);
        pin.setImageTintList(ColorStateList.valueOf(BLUE));
        header.addView(pin, new LinearLayout.LayoutParams(dp(activity, 22), dp(activity, 22)));

        TextView title = new TextView(activity);
        title.setText(R.string.notif_choose_service_area);
        title.setTextColor(TEXT);
        title.setTextSize(16);
        title.setTypeface(font(activity, true));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1f);
        titleParams.leftMargin = dp(activity, 10);
        header.addView(title, titleParams);

        TextView close = new TextView(activity);
        close.setText("×");
        close.setTextColor(MUTED);
        close.setTextSize(26);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription(activity.getString(android.R.string.cancel));
        header.addView(close, new LinearLayout.LayoutParams(dp(activity, 34), dp(activity, 34)));
        close.setOnClickListener(v -> dialog.dismiss());
        card.addView(header);

        View divider = new View(activity);
        divider.setBackgroundColor(LINE);
        card.addView(divider, new LinearLayout.LayoutParams(-1, dp(activity, 1)));

        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(rows, new ScrollView.LayoutParams(-1, -2));
        int listHeight = Math.min(areas.size() * dp(activity, 50), dp(activity, 320));
        card.addView(scroll, new LinearLayout.LayoutParams(-1, listHeight));

        for (DistanceArea area : areas) {
            boolean selected = area.id == selectedId;
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(activity, 18), 0, dp(activity, 18), 0);
            row.setBackgroundColor(selected ? SELECTED_BG : Color.WHITE);
            row.setClickable(true);
            row.setFocusable(true);

            TextView label = new TextView(activity);
            label.setText(area.value == null || area.value.trim().isEmpty()
                    ? String.valueOf(area.id) : area.value);
            label.setTextColor(selected ? BLUE : TEXT);
            label.setTextSize(15);
            label.setTypeface(font(activity, selected));
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));

            if (selected) {
                TextView check = new TextView(activity);
                check.setText("✓");
                check.setTextColor(BLUE);
                check.setTextSize(20);
                check.setTypeface(font(activity, true));
                row.addView(check, new LinearLayout.LayoutParams(-2, -2));
            }

            row.setOnClickListener(v -> {
                selectionMade[0] = true;
                dialog.dismiss();
                onSelected.onSelected(area);
            });
            rows.addView(row, new LinearLayout.LayoutParams(-1, dp(activity, 50)));
        }

        TextView cancel = new TextView(activity);
        cancel.setText(R.string.send_cancel);
        cancel.setTextColor(BLUE);
        cancel.setTextSize(14);
        cancel.setTypeface(font(activity, true));
        cancel.setGravity(Gravity.CENTER);
        cancel.setBackground(rounded(Color.WHITE, dp(activity, 16), BLUE, dp(activity, 1)));
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        cancelParams.setMargins(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 16));
        card.addView(cancel, cancelParams);
        cancel.setOnClickListener(v -> dialog.dismiss());

        dialog.setContentView(card);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.48f;
            params.width = (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.88f);
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            window.setAttributes(params);
        }
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(
                    (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.88f),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private static GradientDrawable rounded(int fill, float radius, int stroke, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeWidth > 0) drawable.setStroke(strokeWidth, stroke);
        return drawable;
    }

    private static Typeface font(Context context, boolean bold) {
        Typeface typeface = ResourcesCompat.getFont(
                context, bold ? R.font.poppins_bold : R.font.poppins_regular);
        return typeface != null ? typeface : Typeface.create(
                "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}