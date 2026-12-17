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

    const model = process.env.GEMINI_MODEL || "gemini-3.8-flash";
    const response = await fetch(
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

    const data = await response.json();
    if (!response.ok) {
      const message = data?.error?.message || "Gemini request failed.";
      return res.status(response.status >= 400 && response.status < 600 ? response.status : 502)
        .json({ error: message });
    }

    const answer = data?.candidates?.[0]?.content?.parts
      ?.map((part) => part.text || "")
      .join("")
      .trim();

    if (!answer) {
      return res.status(502).json({ error: "Gemini returned an empty response. Please try again." });
    }

    return res.status(200).json({ reply: answer });
  } catch (error) {
    return res.status(500).json({ error: "JARVIS could not reach Gemini. Please try again." });
  }
}
