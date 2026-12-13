package com.pattacare.patient.core.data.session

import javax.inject.Qualifier

/** A coroutine scope that lives as long as the app, for work that must finish after a screen closes. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope
