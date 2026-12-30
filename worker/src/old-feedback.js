// handset-feedback, the address the app's own feedback form used up to 2.0.3. Copies of that address
// can live on in caches and old installs, so everything sent here goes to the Handset server.
const SERVER = "https://handset-api.handset-store.workers.dev/feedback";

export default {
  async fetch(request, env) {
    if (request.method === "GET") return Response.json({ ok: true, service: "handset-feedback" });
    if (request.method !== "POST") return Response.json({ error: "Method not allowed" }, { status: 405 });
    // The binding, because one workers.dev address cannot call another by its URL.
    return env.API.fetch(new Request(SERVER, request));
  },
};
