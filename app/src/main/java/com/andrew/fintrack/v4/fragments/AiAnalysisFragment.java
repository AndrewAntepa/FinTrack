package com.andrew.fintrack.v4.fragments;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.andrew.fintrack.R;
import com.andrew.fintrack.auth.AuthManager;
import com.andrew.fintrack.auth.PairingActivity;
import com.andrew.fintrack.network.ApiClient;
import com.andrew.fintrack.network.dto.AiAnalysisRequest;
import com.andrew.fintrack.network.dto.AiAnalysisResponse;
import com.andrew.fintrack.v4.analysis.AiAnalysisStore;
import com.google.android.material.button.MaterialButton;

import java.net.SocketTimeoutException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Analytics → AI analysis. One button requests a full 3-month report; the
 * latest successful result is stored locally until the next request.
 */
public final class AiAnalysisFragment extends Fragment {
    private static final String PERIOD = "last_3_months";

    private MaterialButton analyzeButton;
    private MaterialButton retryButton;
    private View loadingRow;
    private View analysisCard;
    private View analysisEmpty;
    private TextView analysisText;
    private TextView errorText;
    private TextView lastAnalysisAt;

    private Call<AiAnalysisResponse> currentCall;
    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_ai_analysis, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        analyzeButton = view.findViewById(R.id.aiAnalysisButton);
        retryButton = view.findViewById(R.id.aiRetryButton);
        loadingRow = view.findViewById(R.id.aiLoadingRow);
        analysisCard = view.findViewById(R.id.aiAnalysisCard);
        analysisEmpty = view.findViewById(R.id.aiAnalysisEmpty);
        analysisText = view.findViewById(R.id.aiAnalysisText);
        errorText = view.findViewById(R.id.aiErrorText);
        lastAnalysisAt = view.findViewById(R.id.aiLastAnalysisAt);

        analyzeButton.setOnClickListener(v -> startAnalysis());
        retryButton.setOnClickListener(v -> startAnalysis());
        renderSavedAnalysis();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getView() != null && currentCall == null) {
            renderSavedAnalysis();
        }
    }

    @Override
    public void onDestroyView() {
        if (currentCall != null) {
            currentCall.cancel();
            currentCall = null;
        }
        analyzeButton = null;
        retryButton = null;
        loadingRow = null;
        analysisCard = null;
        analysisEmpty = null;
        analysisText = null;
        errorText = null;
        lastAnalysisAt = null;
        super.onDestroyView();
    }

    private void renderSavedAnalysis() {
        if (!isAdded() || getView() == null) {
            return;
        }
        String saved = AiAnalysisStore.getAnalysis(requireContext());
        long savedAt = AiAnalysisStore.getSavedAt(requireContext());
        if (saved != null && !saved.trim().isEmpty()) {
            analysisText.setText(formatAnalysisText(saved));
            analysisCard.setVisibility(View.VISIBLE);
            analysisEmpty.setVisibility(View.GONE);
            showLastAnalysisAt(savedAt);
        } else {
            analysisCard.setVisibility(View.GONE);
            analysisEmpty.setVisibility(View.VISIBLE);
            lastAnalysisAt.setVisibility(View.GONE);
        }
    }

    private void startAnalysis() {
        if (!isAdded() || getView() == null) {
            return;
        }
        if (!AuthManager.getInstance(requireContext()).isPaired()) {
            showError("Устройство не подключено. Подключите его в настройках.");
            redirectToPairing();
            return;
        }
        if (currentCall != null) {
            return;
        }

        setLoading(true);
        errorText.setVisibility(View.GONE);
        retryButton.setVisibility(View.GONE);

        currentCall = ApiClient.getAiService(requireContext())
                .aiAnalysis(new AiAnalysisRequest(PERIOD));
        currentCall.enqueue(new Callback<AiAnalysisResponse>() {
            @Override
            public void onResponse(@NonNull Call<AiAnalysisResponse> call,
                                   @NonNull Response<AiAnalysisResponse> response) {
                if (currentCall != call) {
                    return;
                }
                currentCall = null;
                if (!isAdded() || getView() == null) {
                    return;
                }
                AiAnalysisResponse body = response.body();
                if (response.isSuccessful() && body != null
                        && body.getAnalysis() != null
                        && !body.getAnalysis().trim().isEmpty()) {
                    long savedAt = System.currentTimeMillis();
                    AiAnalysisStore.save(requireContext(), body.getAnalysis(), savedAt);
                    setLoading(false);
                    analysisText.setText(formatAnalysisText(body.getAnalysis()));
                    analysisCard.setVisibility(View.VISIBLE);
                    analysisEmpty.setVisibility(View.GONE);
                    showLastAnalysisAt(savedAt);
                    errorText.setVisibility(View.GONE);
                    retryButton.setVisibility(View.GONE);
                } else if (response.code() == 401) {
                    AuthManager.getInstance(requireContext()).clearSession();
                    setLoading(false);
                    showError("Сессия истекла. Подключите устройство заново.");
                    redirectToPairing();
                } else {
                    setLoading(false);
                    showError(ApiClient.errorMessage(response,
                            "Не удалось получить анализ. Попробуйте ещё раз."));
                }
            }

            @Override
            public void onFailure(@NonNull Call<AiAnalysisResponse> call, @NonNull Throwable throwable) {
                if (currentCall != call) {
                    return;
                }
                currentCall = null;
                if (!isAdded() || getView() == null) {
                    return;
                }
                setLoading(false);
                String message = throwable instanceof SocketTimeoutException
                        ? "Сервер не ответил за 6 минут. Попробуйте позже."
                        : "Не удалось связаться с сервером. Проверьте подключение.";
                showError(message);
            }
        });
    }

    private void setLoading(boolean loading) {
        if (analyzeButton == null || loadingRow == null) {
            return;
        }
        analyzeButton.setVisibility(loading ? View.GONE : View.VISIBLE);
        loadingRow.setVisibility(loading ? View.VISIBLE : View.GONE);
    }

    private void showError(String message) {
        if (errorText == null) {
            return;
        }
        errorText.setText(message);
        errorText.setVisibility(View.VISIBLE);
        retryButton.setVisibility(View.VISIBLE);
        analyzeButton.setVisibility(View.VISIBLE);
        renderSavedAnalysis();
    }

    private void showLastAnalysisAt(long timestamp) {
        if (lastAnalysisAt == null || timestamp <= 0) {
            if (lastAnalysisAt != null) {
                lastAnalysisAt.setVisibility(View.GONE);
            }
            return;
        }
        lastAnalysisAt.setText("Последний анализ: " + dateFormat.format(new Date(timestamp)));
        lastAnalysisAt.setVisibility(View.VISIBLE);
    }

    /**
     * Converts the light Markdown the model may emit into plain styled text:
     * "* " / "- " bullets become "• ", paired **bold** becomes a bold span,
     * and stray markers are removed.
     */
    static CharSequence formatAnalysisText(String raw) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        if (raw == null) {
            return out;
        }
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            appendFormattedLine(out, lines[i]);
        }
        return out;
    }

    private static void appendFormattedLine(SpannableStringBuilder out, String line) {
        int start = 0;
        while (start < line.length() && Character.isWhitespace(line.charAt(start))) {
            start++;
        }
        out.append(line, 0, start);
        String body = line.substring(start);
        if (body.startsWith("* ") || body.startsWith("- ")) {
            body = "• " + body.substring(2);
        }
        appendInline(out, body);
    }

    private static void appendInline(SpannableStringBuilder out, String text) {
        int pos = 0;
        while (pos < text.length()) {
            int open = text.indexOf("**", pos);
            if (open < 0) {
                appendPlain(out, text.substring(pos));
                return;
            }
            int close = text.indexOf("**", open + 2);
            if (close < 0) {
                appendPlain(out, text.substring(pos));
                return;
            }
            appendPlain(out, text.substring(pos, open));
            int spanStart = out.length();
            appendPlain(out, text.substring(open + 2, close));
            int spanEnd = out.length();
            if (spanEnd > spanStart) {
                out.setSpan(new StyleSpan(Typeface.BOLD), spanStart, spanEnd,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            pos = close + 2;
        }
    }

    private static void appendPlain(SpannableStringBuilder out, String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '*' || c == '#') {
                continue;
            }
            out.append(c);
        }
    }

    private void redirectToPairing() {
        if (!isAdded()) {
            return;
        }
        Intent intent = new Intent(requireContext(), PairingActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        requireActivity().finish();
    }
}
