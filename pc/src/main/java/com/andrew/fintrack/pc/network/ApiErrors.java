package com.andrew.fintrack.pc.network;

import com.andrew.fintrack.pc.network.dto.ApiError;
import com.google.gson.Gson;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertificateException;

import javax.net.ssl.SSLException;

import okhttp3.ResponseBody;
import retrofit2.Response;

/**
 * Translates HTTP and network failures into short Russian messages.
 */
public final class ApiErrors {
    private static final Gson GSON = new Gson();

    private ApiErrors() {
    }

    public static String message(Response<?> response) {
        String code = null;
        String serverMessage = null;
        try (ResponseBody body = response.errorBody()) {
            if (body != null) {
                ApiError error = GSON.fromJson(body.string(), ApiError.class);
                if (error != null) {
                    code = error.getError();
                    serverMessage = error.getMessage();
                }
            }
        } catch (Exception ignored) {
            // Fall back to the status code below.
        }
        String friendly = friendly(code);
        if (friendly != null) {
            return friendly;
        }
        if (serverMessage != null && !serverMessage.trim().isEmpty()) {
            return serverMessage;
        }
        return "Ошибка сервера: HTTP " + response.code();
    }

    public static String network(Throwable throwable) {
        Throwable cause = throwable;
        while (cause != null) {
            if (cause instanceof UnknownHostException || cause instanceof ConnectException) {
                return "Не удалось подключиться к серверу. Проверьте адрес сервера и сеть.";
            }
            if (cause instanceof SocketTimeoutException) {
                return "Сервер не ответил вовремя. Попробуйте ещё раз.";
            }
            if (cause instanceof SSLException || cause instanceof CertificateException) {
                String detail = cause.getMessage();
                if (detail == null || detail.trim().isEmpty()) {
                    return "Не удалось установить защищённое соединение (TLS). "
                            + "Проверьте сертификат и адрес сервера.";
                }
                return "Не удалось установить защищённое соединение (TLS): " + detail;
            }
            cause = cause.getCause();
        }
        if (throwable instanceof IOException) {
            String detail = throwable.getMessage();
            if (detail == null || detail.trim().isEmpty()) {
                return "Ошибка сети. Проверьте адрес сервера и подключение.";
            }
            return "Ошибка сети: " + detail;
        }
        return throwable.getMessage() == null ? "Неизвестная ошибка" : throwable.getMessage();
    }

    private static String friendly(String code) {
        if (code == null) {
            return null;
        }
        switch (code) {
            case "invalid_pairing_code":
                return "Неверный или просроченный код подключения.";
            case "unauthorized":
                return "Сессия недействительна. Подключите устройство заново.";
            case "validation_error":
            case "invalid_request":
                return "Проверьте введённые данные.";
            case "account_not_found":
                return "Счёт не найден. Обновите список счетов.";
            case "same_account":
                return "Счета списания и зачисления должны отличаться.";
            case "transfer_from_credit_card":
                return "Нельзя переводить с кредитной карты.";
            case "insufficient_funds":
                return "Недостаточно средств на счёте.";
            case "use_credit_card_repayment_endpoint":
                return "Для погашения кредитки используйте отдельную форму.";
            case "overpayment":
                return "Сумма превышает текущий долг по кредитной карте.";
            case "invalid_credit_account":
                return "Выбранный счёт не является кредитной картой.";
            case "goal_has_savings":
                return "Нельзя удалить цель с накоплениями. Сначала снимите средства.";
            case "insufficient_savings":
                return "В цели недостаточно накоплений.";
            case "goal_initial_exists":
                return "Начальная сумма для этой цели уже задана.";
            case "has_repayments":
                return "Нельзя удалить долг с историей погашений.";
            case "name_exists":
                return "Шаблон с таким названием уже существует.";
            case "not_found":
                return "Запись не найдена. Обновите список.";
            case "unsupported_type":
                return "Поддерживаются только расход и доход.";
            case "operation_conflict":
                return "Эта операция уже была применена.";
            case "internal_error":
                return "Внутренняя ошибка сервера.";
            default:
                return null;
        }
    }
}
