package com.pattacare.patient.core.network

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Converter
import retrofit2.Retrofit
import java.io.IOException
import java.lang.reflect.Type

/**
 * The backend answered, but not in a form this app can read: not JSON, or parts are missing.
 *
 * It is an [IOException], so code that only knows "the call failed" is safe too. The original
 * error is left out on purpose: its text quotes the reply, which can hold health data or tokens.
 */
class UnreadableReplyException : IOException("The reply could not be read")

/** Turns every reply that [json] cannot read into an [UnreadableReplyException]. */
internal class ReadableReplies(private val json: Converter.Factory) : Converter.Factory() {
    override fun responseBodyConverter(
        type: Type,
        annotations: Array<out Annotation>,
        retrofit: Retrofit,
    ): Converter<ResponseBody, *>? {
        val reader = json.responseBodyConverter(type, annotations, retrofit) ?: return null
        return Converter<ResponseBody, Any?> { body ->
            try {
                reader.convert(body)
            } catch (_: IllegalArgumentException) {
                // What the JSON library throws for a reply of the wrong form.
                throw UnreadableReplyException()
            }
        }
    }

    override fun requestBodyConverter(
        type: Type,
        parameterAnnotations: Array<out Annotation>,
        methodAnnotations: Array<out Annotation>,
        retrofit: Retrofit,
    ): Converter<*, RequestBody>? = json.requestBodyConverter(type, parameterAnnotations, methodAnnotations, retrofit)
}
