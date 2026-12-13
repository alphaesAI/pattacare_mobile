package com.pattacare.patient.core.network

/**
 * Where the backend is. The app module provides this from its build settings: the local backend
 * for debug builds, https only for release builds.
 */
data class NetworkConfig(val baseUrl: String)
