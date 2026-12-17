import { useContext, useEffect, useRef, useState } from "react";
import axios from "axios";
import { FaPaperPlane, FaRedo, FaRobot, FaSeedling, FaTimes } from "react-icons/fa";
import { AppContext } from "../context/AppContext";

const INITIAL_MESSAGES = [
  {
    role: "assistant",
    text: "👋 Hi! I’m your Agri Assistant.\nAsk me what crop to grow (tell me your soil & weather), or ask about soil and plant diseases.",
  },
];

const ChatBot = () => {
  const { backendUrl, userId } = useContext(AppContext);
  const [open, setOpen] = useState(false);
  const [message, setMessage] = useState("");
  const [messages, setMessages] = useState(INITIAL_MESSAGES);
  const [interactionId, setInteractionId] = useState(null);
  const [loading, setLoading] = useState(false);
  const bottomRef = useRef(null);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages, loading, open]);

  const handleReset = () => {
    setMessages(INITIAL_MESSAGES);
    setInteractionId(null);
    setMessage("");
  };

  const handleSend = async (e) => {
    e?.preventDefault();
    const trimmed = message.trim();
    if (!trimmed || loading) return;

    setMessages((prev) => [...prev, { role: "user", text: trimmed }]);
    setMessage("");
    setLoading(true);

    try {
      const apiBase = backendUrl || "http://localhost:8080";
      const { data } = await axios.post(`${apiBase}/api/chat`, {
        message: trimmed,
        previousInteractionId: interactionId,
        userId: userId || null,
      });

      if (data.interactionId) {
        setInteractionId(data.interactionId);
      }

      setMessages((prev) => [
        ...prev,
        {
          role: "assistant",
          text: data.reply || "No response received.",
          prediction: data.prediction || null,
          modelInputs: data.modelInputs || null,
        },
      ]);
    } catch (error) {
      const errText =
        error.response?.data?.reply ||
        error.message ||
        "Unable to reach Agri Assistant.";
      setMessages((prev) => [
        ...prev,
        { role: "assistant", text: `⚠️ ${errText}` },
      ]);
    } finally {
      setLoading(false);
    }
  };

  return (
    <>
      <button
        onClick={() => setOpen(!open)}
        className="fixed bottom-6 right-6 z-50 bg-green-700 text-white w-14 h-14 rounded-full shadow-lg flex items-center justify-center text-2xl hover:bg-green-800 transition"
        aria-label="Open Agri Assistant"
      >
        <FaRobot />
      </button>

      {open && (
        <div className="fixed bottom-24 right-6 z-50 w-80 sm:w-96 bg-white rounded-2xl shadow-xl border overflow-hidden">
          <div className="bg-green-700 text-white px-4 py-3 flex justify-between items-center">
            <div className="flex items-center gap-2">
              <FaRobot />
              <h3 className="font-semibold">Agri Assistant</h3>
            </div>
            <div className="flex items-center gap-3">
              <button
                type="button"
                onClick={handleReset}
                title="New chat"
                className="hover:text-green-200 transition text-sm"
              >
                <FaRedo />
              </button>
              <button
                type="button"
                onClick={() => setOpen(false)}
                title="Close"
                className="hover:text-green-200 transition"
              >
                <FaTimes />
              </button>
            </div>
          </div>

          <div className="h-80 p-4 overflow-y-auto bg-green-50 text-sm space-y-3">
            {messages.map((msg, idx) => (
              <div
                key={idx}
                className={`p-3 rounded-lg whitespace-pre-line ${
                  msg.role === "user"
                    ? "bg-green-700 text-white ml-auto max-w-[85%] w-fit"
                    : "bg-white text-gray-800 shadow-sm max-w-[90%]"
                }`}
              >
                <div>{msg.text}</div>

                {msg.prediction && (
                  <div className="mt-2 pt-2 border-t border-green-100 text-xs text-green-900 bg-green-50 rounded p-2">
                    <div className="font-semibold flex items-center gap-1 capitalize">
                      <FaSeedling className="text-green-700" />
                      Model Prediction: {msg.prediction.label} (
                      {msg.prediction.confidence}%)
                    </div>
                    {msg.modelInputs && (
                      <div className="mt-1 text-gray-600">
                        N:{msg.modelInputs.n} · P:{msg.modelInputs.p} · K:
                        {msg.modelInputs.k} · pH:{msg.modelInputs.ph} ·{" "}
                        {msg.modelInputs.temperature}°C ·{" "}
                        {msg.modelInputs.humidity}% RH ·{" "}
                        {msg.modelInputs.rainfall}mm
                      </div>
                    )}
                  </div>
                )}
              </div>
            ))}

            {loading && (
              <div className="bg-white text-gray-500 p-3 rounded-lg shadow-sm w-fit italic">
                Thinking...
              </div>
            )}

            <div ref={bottomRef} />
          </div>

          <form onSubmit={handleSend} className="border-t p-3 flex gap-2">
            <input
              type="text"
              value={message}
              onChange={(e) => setMessage(e.target.value)}
              placeholder="Ask e.g. What crop should I grow?"
              disabled={loading}
              className="flex-1 px-3 py-2 border rounded-lg text-sm focus:ring-2 focus:ring-green-500 outline-none"
            />
            <button
              type="submit"
              disabled={loading || !message.trim()}
              className="bg-green-700 text-white px-4 rounded-lg hover:bg-green-800 disabled:opacity-50 transition flex items-center justify-center"
            >
              <FaPaperPlane />
            </button>
          </form>
        </div>
      )}
    </>
  );
};

export default ChatBot;
