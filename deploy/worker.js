/**
 * Static host for the Android APK download page.
 *
 * Everything lives in ./public. The only logic here is that a request for the
 * APK must download as an Android package instead of being sniffed into
 * something a browser tries to open.
 */
export default {
  async fetch(request, env) {
    const response = await env.ASSETS.fetch(request);
    const { pathname } = new URL(request.url);

    if (!pathname.endsWith('.apk')) {
      return response;
    }

    const headers = new Headers(response.headers);
    headers.set('Content-Type', 'application/vnd.android.package-archive');
    headers.set('Content-Disposition', 'attachment; filename="disaster-mesh.apk"');

    return new Response(response.body, { status: response.status, headers });
  },
};
