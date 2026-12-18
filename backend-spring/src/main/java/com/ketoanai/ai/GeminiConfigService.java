package com.ketoanai.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.genai.Client;
import com.ketoanai.exception.GeminiApiException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeTypeUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

@Service
public class GeminiConfigService {

    public static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";

    public static final List<Map<String, String>> SUPPORTED_MODELS = List.of(
            Map.of("id", "gemini-3.5-flash-lite", "label", "Gemini 3.5 Flash-Lite (Khuyên dùng — Nhanh, Vision + Tool Calling)"),
            Map.of("id", "gemini-3-flash-preview", "label", "Gemini 3 Flash Preview (Cân bằng tốc độ & suy luận)"),
            Map.of("id", "gemini-3.1-pro-preview", "label", "Gemini 3.1 Pro Preview (Phân tích CFO & Kiểm toán chuyên sâu)")
    );

    @Value("${ketoan.data-dir:../data}")
    private String dataDir;

    private final ObjectMapper objectMapper;
    private final ToolCallingManager toolCallingManager;

    public GeminiConfigService(ObjectMapper objectMapper, ToolCallingManager toolCallingManager) {
        this.objectMapper = objectMapper;
        this.toolCallingManager = toolCallingManager;
    }

    private Path configPath() {
        return Paths.get(dataDir).toAbsolutePath().normalize().resolve("local_config.json");
    }

    public synchronized Map<String, Object> loadConfig() {
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("api_key", "");
        cfg.put("model", DEFAULT_MODEL);
        cfg.put("temperature", 0.2);
        cfg.put("key_source", "NONE");

        Path p = configPath();
        if (Files.exists(p)) {
            try {
                String json = Files.readString(p).replace("\uFEFF", "");
                Map<String, Object> saved = objectMapper.readValue(json, new TypeReference<>() {});
                if (saved.containsKey("api_key")) cfg.put("api_key", String.valueOf(saved.get("api_key") == null ? "" : saved.get("api_key")));
                if (saved.containsKey("model") && saved.get("model") != null && !String.valueOf(saved.get("model")).isBlank()) {
                    cfg.put("model", String.valueOf(saved.get("model")));
                }
                if (saved.containsKey("temperature") && saved.get("temperature") instanceof Number n) {
                    cfg.put("temperature", n.doubleValue());
                }
            } catch (Exception ignored) {}
        }

        String key = String.valueOf(cfg.get("api_key")).trim();
        if (key.isEmpty()) {
            String env = System.getenv("GEMINI_API_KEY");
            if (env == null || env.isBlank()) env = System.getenv("GOOGLE_API_KEY");
            if (env != null && !env.isBlank()) {
                cfg.put("api_key", env.trim());
                cfg.put("key_source", "ENV");
            }
        } else {
            cfg.put("key_source", "LOCAL_CONFIG");
        }
        return cfg;
    }

    public synchronized Map<String, Object> saveConfig(String apiKey, String model, Double temperature) {
        Map<String, Object> existing = new LinkedHashMap<>();
        Path p = configPath();
        try {
            Files.createDirectories(p.getParent());
            if (Files.exists(p)) {
                existing.putAll(objectMapper.readValue(Files.readString(p).replace("\uFEFF", ""), new TypeReference<>() {}));
            }
            if (apiKey != null) existing.put("api_key", apiKey.trim());
            if (model != null && !model.isBlank()) existing.put("model", model.trim());
            if (temperature != null) existing.put("temperature", Math.max(0.0, Math.min(1.0, temperature)));
            Files.writeString(p, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(existing));
        } catch (Exception e) {
            throw new GeminiApiException("Không thể lưu cấu hình Gemini: " + e.getMessage(), e);
        }
        return getPublicConfig();
    }

    public Map<String, Object> getPublicConfig() {
        Map<String, Object> cfg = loadConfig();
        String key = String.valueOf(cfg.get("api_key"));
        String masked = "";
        if (!key.isEmpty()) {
            masked = key.length() > 12 ? key.substring(0, 6) + "..." + key.substring(key.length() - 4) : "***";
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("configured", !key.isEmpty());
        out.put("api_key_masked", masked);
        out.put("key_source", cfg.get("key_source"));
        out.put("model", cfg.get("model"));
        out.put("temperature", cfg.get("temperature"));
        out.put("supported_models", SUPPORTED_MODELS);
        return out;
    }

    public ChatClient buildLiveChatClient(String apiKey, String model, double temperature) {
        try {
            Client genAiClient = Client.builder()
                    .apiKey(apiKey)
                    .build();

            GoogleGenAiChatOptions options = GoogleGenAiChatOptions.builder()
                    .model(model)
                    .temperature(temperature)
                    .build();

            GoogleGenAiChatModel chatModel = GoogleGenAiChatModel.builder()
                    .genAiClient(genAiClient)
                    .defaultOptions(options)
                    .toolCallingManager(toolCallingManager)
                    .build();

            return ChatClient.builder(chatModel).build();
        } catch (Exception e) {
            throw new GeminiApiException("Không thể khởi tạo Spring AI GoogleGenAiChatModel: " + rootCauseMessage(e), e);
        }
    }

    public Map<String, Object> testConnection(String keyOverride, String modelOverride) {
        Map<String, Object> cfg = loadConfig();
        String key = (keyOverride != null && !keyOverride.isBlank()) ? keyOverride.trim() : String.valueOf(cfg.get("api_key"));
        String model = (modelOverride != null && !modelOverride.isBlank()) ? modelOverride.trim() : String.valueOf(cfg.get("model"));
        if (key.isEmpty()) {
            throw new GeminiApiException("Vui lòng nhập Gemini API Key trước khi kiểm tra kết nối.");
        }
        try {
            ChatClient client = buildLiveChatClient(key, model, 0.0);
            String reply = client.prompt()
                    .system("Respond with OK and your model readiness in Vietnamese in one short sentence.")
                    .user("Kiểm tra kết nối KeToanAI trên Spring AI.")
                    .call()
                    .content();
            return Map.of("ok", true, "model", model, "message", reply != null ? reply : "Kết nối Spring AI Gemini thành công!");
        } catch (Exception e) {
            throw new GeminiApiException("Gemini API lỗi: " + rootCauseMessage(e), e);
        }
    }

    public Map<String, Object> extractInvoiceWithVision(String apiKey, String model, byte[] fileBytes, String mimeType, String filename) {
        try {
            ChatClient client = buildLiveChatClient(apiKey, model, 0.0);
            String promptText = "Tệp hóa đơn: " + filename + "\n"
                    + "Bạn là trợ lý số hóa hóa đơn kế toán Việt Nam chuẩn Thông tư 200 (giống MISA AVA). "
                    + "Hãy đọc chính xác hóa đơn trong tệp đính kèm. Công ty của chúng tôi là Công ty TNHH Thương mại & Công nghệ Minh Tâm (MST: 0108923456). "
                    + "Chỉ trả về DUY NHẤT một JSON object hợp lệ (không bọc markdown ```json) với các khóa: "
                    + "invoice_no, invoice_series, invoice_date (YYYY-MM-DD), direction (INBOUND hoặc OUTBOUND), "
                    + "partner_name, partner_tax_code, payment_method (BANK_TRANSFER hoặc CASH), subtotal (number), vat_rate (number 0/5/8/10), "
                    + "vat_amount (number), total_amount (number), suggested_debit_account, suggested_credit_account, notes, "
                    + "items (mảng object gồm name, qty, unit_price, amount).";

            Media media = Media.builder()
                    .mimeType(MimeTypeUtils.parseMimeType(mimeType != null && !mimeType.isBlank() ? mimeType : "image/png"))
                    .data(new ByteArrayResource(fileBytes))
                    .build();

            UserMessage userMsg = UserMessage.builder()
                    .text(promptText)
                    .media(media)
                    .build();

            String raw = client.prompt(new Prompt(userMsg)).call().content();
            String cleaned = raw == null ? "{}" : raw.trim()
                    .replaceAll("^```json\\s*", "")
                    .replaceAll("^```\\s*", "")
                    .replaceAll("\\s*```$", "")
                    .trim();
            Map<String, Object> parsed = objectMapper.readValue(cleaned, new TypeReference<>() {});
            parsed.put("source", "OCR");
            return parsed;
        } catch (Exception e) {
            throw new GeminiApiException("Gemini Vision OCR lỗi: " + rootCauseMessage(e), e);
        }
    }

    public String rootCauseMessage(Throwable t) {
        if (t == null) return "Unknown error";
        Throwable cur = t;
        String lastMsg = t.getMessage();
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
            if (cur.getMessage() != null && !cur.getMessage().isBlank()) {
                lastMsg = cur.getMessage();
            }
        }
        return lastMsg != null && !lastMsg.isBlank() ? lastMsg : t.getClass().getSimpleName();
    }
}
