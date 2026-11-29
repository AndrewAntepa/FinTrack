package com.andrew.fintrack.pc.network;

import com.andrew.fintrack.pc.network.dto.AccountListResponse;
import com.andrew.fintrack.pc.network.dto.BudgetDto;
import com.andrew.fintrack.pc.network.dto.BudgetListResponse;
import com.andrew.fintrack.pc.network.dto.CategoryListResponse;
import com.andrew.fintrack.pc.network.dto.CreateBudgetRequest;
import com.andrew.fintrack.pc.network.dto.CreateCreditPaymentRequest;
import com.andrew.fintrack.pc.network.dto.CreateDebtRepaymentRequest;
import com.andrew.fintrack.pc.network.dto.CreateDebtRequest;
import com.andrew.fintrack.pc.network.dto.CreateFavoriteRequest;
import com.andrew.fintrack.pc.network.dto.CreateGoalRequest;
import com.andrew.fintrack.pc.network.dto.CreateRecurringRequest;
import com.andrew.fintrack.pc.network.dto.CreateTransactionRequest;
import com.andrew.fintrack.pc.network.dto.CreateTransferRequest;
import com.andrew.fintrack.pc.network.dto.CreditPaymentResponse;
import com.andrew.fintrack.pc.network.dto.DebtDto;
import com.andrew.fintrack.pc.network.dto.DebtListResponse;
import com.andrew.fintrack.pc.network.dto.DebtRepaymentListResponse;
import com.andrew.fintrack.pc.network.dto.DebtRepaymentResponse;
import com.andrew.fintrack.pc.network.dto.FavoriteDto;
import com.andrew.fintrack.pc.network.dto.FavoriteListResponse;
import com.andrew.fintrack.pc.network.dto.GoalCreateResponse;
import com.andrew.fintrack.pc.network.dto.GoalDepositRequest;
import com.andrew.fintrack.pc.network.dto.GoalDto;
import com.andrew.fintrack.pc.network.dto.GoalListResponse;
import com.andrew.fintrack.pc.network.dto.GoalTransferResponse;
import com.andrew.fintrack.pc.network.dto.GoalWithdrawRequest;
import com.andrew.fintrack.pc.network.dto.MeResponse;
import com.andrew.fintrack.pc.network.dto.PairRequest;
import com.andrew.fintrack.pc.network.dto.PairResponse;
import com.andrew.fintrack.pc.network.dto.RecurringDto;
import com.andrew.fintrack.pc.network.dto.RecurringListResponse;
import com.andrew.fintrack.pc.network.dto.TransactionDto;
import com.andrew.fintrack.pc.network.dto.TransactionListResponse;
import com.andrew.fintrack.pc.network.dto.TransferResponse;
import com.andrew.fintrack.pc.network.dto.UpdateBudgetRequest;
import com.andrew.fintrack.pc.network.dto.UpdateDebtRequest;
import com.andrew.fintrack.pc.network.dto.UpdateFavoriteRequest;
import com.andrew.fintrack.pc.network.dto.UpdateGoalRequest;
import com.andrew.fintrack.pc.network.dto.UpdateRecurringRequest;
import com.andrew.fintrack.pc.network.dto.VoidTransactionRequest;
import com.andrew.fintrack.pc.network.dto.VoidTransactionResponse;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;

/**
 * REST API used by the PC client (server v1).
 */
public interface ApiService {
    @POST("auth/pair")
    Call<PairResponse> pair(@Body PairRequest request);

    @GET("me")
    Call<MeResponse> me();

    @POST("auth/logout")
    Call<Void> logout();

    @GET("accounts")
    Call<AccountListResponse> accounts();

    @GET("categories")
    Call<CategoryListResponse> categories();

    @GET("transactions")
    Call<TransactionListResponse> transactions(
            @Query("limit") Integer limit,
            @Query("offset") Integer offset,
            @Query("from") String from,
            @Query("to") String to,
            @Query("account_id") String accountId,
            @Query("type") String type);

    @POST("transactions")
    Call<TransactionDto> createTransaction(@Body CreateTransactionRequest request);

    @POST("transfers")
    Call<TransferResponse> createTransfer(@Body CreateTransferRequest request);

    @POST("credit-card-repayments")
    Call<CreditPaymentResponse> createCreditPayment(@Body CreateCreditPaymentRequest request);

    @GET("budgets")
    Call<BudgetListResponse> getBudgets();

    @POST("budgets")
    Call<BudgetDto> createBudget(@Body CreateBudgetRequest request);

    @PATCH("budgets/{id}")
    Call<BudgetDto> updateBudget(@Path("id") String id, @Body UpdateBudgetRequest request);

    @DELETE("budgets/{id}")
    Call<Void> deleteBudget(@Path("id") String id);

    @GET("goals")
    Call<GoalListResponse> getGoals();

    @POST("goals")
    Call<GoalCreateResponse> createGoal(@Body CreateGoalRequest request);

    @PATCH("goals/{id}")
    Call<GoalDto> updateGoal(@Path("id") String id, @Body UpdateGoalRequest request);

    @DELETE("goals/{id}")
    Call<Void> deleteGoal(@Path("id") String id);

    @POST("goals/{id}/deposits")
    Call<GoalTransferResponse> depositToGoal(@Path("id") String id,
                                             @Body GoalDepositRequest request);

    @POST("goals/{id}/withdrawals")
    Call<GoalTransferResponse> withdrawFromGoal(@Path("id") String id,
                                                @Body GoalWithdrawRequest request);

    @GET("debts")
    Call<DebtListResponse> getDebts(@Query("direction") String direction);

    default Call<DebtListResponse> getDebts() {
        return getDebts(null);
    }

    @POST("debts")
    Call<DebtDto> createDebt(@Body CreateDebtRequest request);

    @PATCH("debts/{id}")
    Call<DebtDto> updateDebt(@Path("id") String id, @Body UpdateDebtRequest request);

    @DELETE("debts/{id}")
    Call<Void> deleteDebt(@Path("id") String id);

    @POST("debts/{id}/repayments")
    Call<DebtRepaymentResponse> createDebtRepayment(@Path("id") String id,
                                                    @Body CreateDebtRepaymentRequest request);

    @GET("debts/{id}/repayments")
    Call<DebtRepaymentListResponse> getDebtRepayments(@Path("id") String id);

    @GET("favorites")
    Call<FavoriteListResponse> getFavorites();

    @POST("favorites")
    Call<FavoriteDto> createFavorite(@Body CreateFavoriteRequest request);

    @PATCH("favorites/{id}")
    Call<FavoriteDto> updateFavorite(@Path("id") String id, @Body UpdateFavoriteRequest request);

    @DELETE("favorites/{id}")
    Call<Void> deleteFavorite(@Path("id") String id);

    @GET("recurring")
    Call<RecurringListResponse> getRecurring();

    @POST("recurring")
    Call<RecurringDto> createRecurring(@Body CreateRecurringRequest request);

    @PATCH("recurring/{id}")
    Call<RecurringDto> updateRecurring(@Path("id") String id, @Body UpdateRecurringRequest request);

    @DELETE("recurring/{id}")
    Call<Void> deleteRecurring(@Path("id") String id);

    @DELETE("transactions/{id}")
    Call<Void> deleteTransaction(@Path("id") String id);

    @POST("transactions/{id}/void")
    Call<VoidTransactionResponse> voidTransaction(@Path("id") String id,
                                                  @Body VoidTransactionRequest request);
}
