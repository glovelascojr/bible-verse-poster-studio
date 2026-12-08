package com.catholicstudio.bibleverseposter.data.remote.stock.network

interface StockHttpClient {
    val config: StockNetworkConfig

    suspend fun execute(request: StockHttpRequest): StockHttpResult
}
