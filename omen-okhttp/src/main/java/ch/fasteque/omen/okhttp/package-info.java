/**
 * OkHttp adapter for Omen: {@link ch.fasteque.omen.okhttp.OmenInterceptor} runs every response of an
 * {@code OkHttpClient} (and so of Retrofit and most OpenAPI-generated clients) through Omen's rules.
 *
 * <pre>{@code
 * OkHttpClient client = new OkHttpClient.Builder()
 *     .addInterceptor(new OmenInterceptor(omen))
 *     .build();
 * }</pre>
 *
 * <p>Outside strict mode the interceptor is read-only: it never changes the request, the response or the outcome
 * of the call. In strict mode a failing response surfaces as
 * {@link ch.fasteque.omen.okhttp.OmenStrictModeIOException}, which OkHttp reports like any I/O failure, for
 * synchronous and asynchronous calls alike. See {@link ch.fasteque.omen.okhttp.OmenInterceptor} for where to
 * install it in the chain.
 *
 * <p>This module depends on OkHttp 5, which itself brings in Okio and the Kotlin standard library. Applications
 * already using OkHttp have both.
 */
package ch.fasteque.omen.okhttp;
