package com.hakan.notdefteri.data

/**
 * Notların saklandığı depo bölümü. Kullanıcı istediği kadar depo oluşturabilir.
 * id = 0 ilk sürümlerden gelen varsayılan "DEPO"dur; eski sürümde depoya taşınan notlar buradadır.
 */
data class Depot(
    val id: Int,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)
