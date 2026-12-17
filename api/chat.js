export default async function handler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return res.status(405).json({ error: "Method not allowed" });
  }

  const apiKey = process.env.GEMINI_API_KEY;
  if (!apiKey) {
    return res.status(500).json({ error: "JARVIS is not configured yet. Add GEMINI_API_KEY in Vercel Environment Variables and redeploy." });
  }

  try {
    const messages = Array.isArray(req.body?.messages) ? req.body.messages : [];
    const contents = messages
      .filter((m) => m && ["user", "assistant"].includes(m.role) && typeof m.text === "string")
      .slice(-20)
      .map((m) => ({
        role: m.role === "assistant" ? "model" : "user",
        parts: [{ text: m.text.slice(0, 6000) }]
      }));

    if (!contents.length || contents[contents.length - 1].role !== "user") {
      return res.status(400).json({ error: "Please send a message first." });
    }

    const primaryModel = process.env.GEMINI_MODEL || "gemini-3.8-flash";
    const models = [...new Set([primaryModel, "gemini-3.5-flash-lite"])];
    let lastError = "Gemini is temporarily unavailable.";

    for (const model of models) {
      let response;
      let data = {};

      try {
        response = await fetch(
          `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`,
          {
            method: "POST",
            headers: {
              "Content-Type": "application/json",
              "x-goog-api-key": apiKey
            },
            body: JSON.stringify({
              systemInstruction: {
                parts: [{ text: "You are JARVIS, a helpful personal AI assistant. Be clear, capable, friendly, and concise. Never claim to have performed actions on the user's device unless a connected tool actually did so. If you are unsure, say so." }]
              },
              contents,
              generationConfig: { temperature: 0.7, maxOutputTokens: 1200 }
            })
          }
        );

        data = await response.json().catch(() => ({}));
      } catch (networkError) {
        lastError = "Network error while contacting Gemini.";
        continue;
      }

      if (response.ok) {
        const answer = data?.candidates?.[0]?.content?.parts
          ?.map((part) => part.text || "")
          .join("")
          .trim();

        if (answer) return res.status(200).json({ reply: answer, model });
        lastError = "Gemini returned an empty response.";
        continue;
      }

      const message = data?.error?.message || "Gemini request failed.";
      lastError = message;

      // Retry on a lighter model for temporary overload or availability failures.
      if (![429, 500, 502, 503, 504].includes(response.status)) {
        return res.status(response.status).json({ error: message });
      }
    }

    return res.status(503).json({
      error: "JARVIS tried the primary and fallback Gemini models, but they are temporarily unavailable. Please try again shortly.",
      details: lastError
    });
  } catch (error) {
    return res.status(500).json({ error: "JARVIS could not reach Gemini. Please try again." });
  }
}
