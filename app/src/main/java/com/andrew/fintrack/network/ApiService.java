package com.andrew.fintrack.network;

import com.andrew.fintrack.network.dto.AiAnalysisRequest;
import com.andrew.fintrack.network.dto.AiAnalysisResponse;
import com.andrew.fintrack.network.dto.MeResponse;
import com.andrew.fintrack.network.dto.PairRequest;
import com.andrew.fintrack.network.dto.PairResponse;
import com.andrew.fintrack.network.dto.SyncPullResponse;
import com.andrew.fintrack.network.dto.SyncPushRequest;
import com.andrew.fintrack.network.dto.SyncPushResponse;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Query;

public interface ApiService {
    @POST("auth/pair")
    Call<PairResponse> pair(@Body PairRequest request);

    @GET("me")
    Call<MeResponse> me();

    @POST("auth/logout")
    Call<Void> logout();

    @POST("sync/push")
    Call<SyncPushResponse> syncPush(@Body SyncPushRequest body);

    @GET("sync/pull")
    Call<SyncPullResponse> syncPull(@Query("since") String since,
                                    @Query("since_id") String sinceId,
                                    @Query("limit") int limit);

    @POST("ai/analysis")
    Call<AiAnalysisResponse> aiAnalysis(@Body AiAnalysisRequest body);
}
