// Cloudflare Worker: receives a HOI4 launcher report and opens a GitHub issue.
//
// Environment:
//   REPO          "HOI4MMMaker/HOI5MMMakit"
//   GITHUB_TOKEN  fine-grained token with Issues: Read and write on that repo
//   APP_KEY       shared string; the launcher sends it as X-App-Key
//
// The token never leaves the worker, so the APK holds no GitHub credential.

export default {
  async fetch(request, env) {
    if (request.method !== "POST") return json({ error: "POST only" }, 405);
    if (env.APP_KEY && request.headers.get("X-App-Key") !== env.APP_KEY) {
      return json({ error: "forbidden" }, 403);
    }

    let payload;
    try {
      payload = await request.json();
    } catch (e) {
      return json({ error: "invalid json" }, 400);
    }

    const title = String(payload.title || "HOI4 report").slice(0, 200);
    const body = String(payload.body || "").slice(0, 60000);
    if (body.length < 20) return json({ error: "empty report" }, 400);

    const response = await fetch(
      `https://api.github.com/repos/${env.REPO}/issues`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${env.GITHUB_TOKEN}`,
          Accept: "application/vnd.github+json",
          "User-Agent": "hoi4-report-relay",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ title, body }),
      },
    );

    if (!response.ok) {
      const detail = (await response.text()).slice(0, 300);
      return json({ error: `github ${response.status}`, detail }, 502);
    }

    const issue = await response.json();
    return json({ url: issue.html_url }, 201);
  },
};

function json(data, status) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
