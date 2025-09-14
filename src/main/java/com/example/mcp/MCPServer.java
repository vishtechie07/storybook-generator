package com.example.mcp;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.itextpdf.text.*;
import com.itextpdf.text.pdf.PdfWriter;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MCP (Model Context Protocol) Server for Story Generation
 * 
 * This server implements the MCP protocol using JSON-RPC over stdio.
 * It provides tools for story generation, image creation, and PDF export.
 */
public class MCPServer {
    
    private static final String OPENAI_CHAT_ENDPOINT = "https://api.openai.com/v1/chat/completions";
    private static final String OPENAI_IMAGES_ENDPOINT = "https://api.openai.com/v1/images/generations";
    private static final String OPENAI_MODEL = "gpt-3.5-turbo";
    private static final String DALL_E_MODEL = "dall-e-3";
    
    private final Gson gson = new Gson();
    private final BufferedReader reader;
    private final PrintWriter writer;
    
    // Store stories and images for resource access
    private final Map<String, StoryData> stories = new HashMap<>();
    private int storyCounter = 1;
    
    public MCPServer() {
        this.reader = new BufferedReader(new InputStreamReader(System.in));
        this.writer = new PrintWriter(System.out, true);
    }
    
    public static void main(String[] args) {
        new MCPServer().run();
    }
    
    public void run() {
        try {
            // Send initialize response
            sendInitializeResponse();
            
            // Main message loop
            String line;
            while ((line = reader.readLine()) != null) {
                try {
                    JsonObject message = JsonParser.parseString(line).getAsJsonObject();
                    handleMessage(message);
                } catch (Exception e) {
                    sendError(null, -32603, "Internal error: " + e.getMessage(), null);
                }
            }
        } catch (IOException e) {
            System.err.println("Error reading from stdin: " + e.getMessage());
        }
    }
    
    private void handleMessage(JsonObject message) {
        String method = message.get("method").getAsString();
        JsonElement id = message.get("id");
        
        switch (method) {
            case "initialize":
                sendInitializeResponse();
                break;
                
            case "tools/list":
                sendToolsList(id);
                break;
                
            case "tools/call":
                handleToolCall(message, id);
                break;
                
            case "resources/list":
                sendResourcesList(id);
                break;
                
            case "resources/read":
                handleResourceRead(message, id);
                break;
                
            default:
                sendError(id, -32601, "Method not found", null);
        }
    }
    
    private void sendInitializeResponse() {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("result", new JsonObject());
        response.addProperty("id", 1);
        
        JsonObject capabilities = new JsonObject();
        JsonObject tools = new JsonObject();
        JsonObject resources = new JsonObject();
        capabilities.add("tools", tools);
        capabilities.add("resources", resources);
        
        response.getAsJsonObject("result").add("capabilities", capabilities);
        response.getAsJsonObject("result").addProperty("serverInfo", "Story Generator MCP Server v1.0.0");
        
        sendMessage(response);
    }
    
    private void sendToolsList(JsonElement id) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("result", new JsonObject());
        response.add("id", id);
        
        JsonArray tools = new JsonArray();
        
        // Generate Story Tool
        JsonObject generateStoryTool = new JsonObject();
        generateStoryTool.addProperty("name", "generate_story");
        generateStoryTool.addProperty("description", "Generate a children's story with images based on a prompt");
        
        JsonObject generateStoryInput = new JsonObject();
        generateStoryInput.addProperty("type", "object");
        JsonObject generateStoryProps = new JsonObject();
        
        JsonObject apiKeyProp = new JsonObject();
        apiKeyProp.addProperty("type", "string");
        apiKeyProp.addProperty("description", "OpenAI API key");
        generateStoryProps.add("apiKey", apiKeyProp);
        
        JsonObject promptProp = new JsonObject();
        promptProp.addProperty("type", "string");
        promptProp.addProperty("description", "Story prompt (e.g., 'A brave little mouse who wants to be a knight')");
        generateStoryProps.add("prompt", promptProp);
        
        generateStoryInput.add("properties", generateStoryProps);
        JsonArray required = new JsonArray();
        required.add("apiKey");
        required.add("prompt");
        generateStoryInput.add("required", required);
        
        generateStoryTool.add("inputSchema", generateStoryInput);
        tools.add(generateStoryTool);
        
        // Generate PDF Tool
        JsonObject generatePdfTool = new JsonObject();
        generatePdfTool.addProperty("name", "generate_pdf");
        generatePdfTool.addProperty("description", "Generate a PDF version of a story");
        
        JsonObject generatePdfInput = new JsonObject();
        generatePdfInput.addProperty("type", "object");
        JsonObject generatePdfProps = new JsonObject();
        
        JsonObject storyIdProp = new JsonObject();
        storyIdProp.addProperty("type", "string");
        storyIdProp.addProperty("description", "Story ID to generate PDF for");
        generatePdfProps.add("storyId", storyIdProp);
        
        generatePdfInput.add("properties", generatePdfProps);
        JsonArray pdfRequired = new JsonArray();
        pdfRequired.add("storyId");
        generatePdfInput.add("required", pdfRequired);
        
        generatePdfTool.add("inputSchema", generatePdfInput);
        tools.add(generatePdfTool);
        
        response.getAsJsonObject("result").add("tools", tools);
        sendMessage(response);
    }
    
    private void handleToolCall(JsonObject message, JsonElement id) {
        JsonObject params = message.getAsJsonObject("params");
        String toolName = params.get("name").getAsString();
        JsonObject arguments = params.getAsJsonObject("arguments");
        
        switch (toolName) {
            case "generate_story":
                handleGenerateStory(arguments, id);
                break;
            case "generate_pdf":
                handleGeneratePdf(arguments, id);
                break;
            default:
                sendError(id, -32601, "Tool not found", null);
        }
    }
    
    private void handleGenerateStory(JsonObject arguments, JsonElement id) {
        String apiKey = arguments.get("apiKey").getAsString();
        String prompt = arguments.get("prompt").getAsString();
        
        try {
            // Generate story
            String story = generateStory(prompt, apiKey);
            
            // Extract image prompts and generate images
            java.util.List<String> imagePrompts = extractImagePrompts(story);
            java.util.List<String> imageUrls = new ArrayList<>();
            
            for (String imagePrompt : imagePrompts) {
                String imageUrl = generateImage(imagePrompt, apiKey);
                if (imageUrl != null) {
                    imageUrls.add(imageUrl);
                }
            }
            
            // Store story data
            String storyId = "story_" + storyCounter++;
            StoryData storyData = new StoryData(prompt, story, imageUrls);
            stories.put(storyId, storyData);
            
            // Create response
            JsonObject response = new JsonObject();
            response.addProperty("jsonrpc", "2.0");
            response.add("result", new JsonObject());
            response.add("id", id);
            
            JsonArray content = new JsonArray();
            JsonObject textContent = new JsonObject();
            textContent.addProperty("type", "text");
            textContent.addProperty("text", "Story generated successfully!\n\n" +
                "Story ID: " + storyId + "\n" +
                "Prompt: " + prompt + "\n" +
                "Story: " + story + "\n" +
                "Images: " + imageUrls.size() + " generated");
            content.add(textContent);
            
            response.getAsJsonObject("result").add("content", content);
            response.getAsJsonObject("result").addProperty("isError", false);
            
            sendMessage(response);
            
        } catch (Exception e) {
            sendError(id, -32603, "Failed to generate story: " + e.getMessage(), null);
        }
    }
    
    private void handleGeneratePdf(JsonObject arguments, JsonElement id) {
        String storyId = arguments.get("storyId").getAsString();
        
        StoryData storyData = stories.get(storyId);
        if (storyData == null) {
            sendError(id, -32602, "Story not found", null);
            return;
        }
        
        try {
            byte[] pdfBytes = generatePdf(storyData.getStory(), storyData.getImageUrls(), storyData.getPrompt());
            
            // Convert to base64 for transmission
            String base64Pdf = Base64.getEncoder().encodeToString(pdfBytes);
            
            JsonObject response = new JsonObject();
            response.addProperty("jsonrpc", "2.0");
            response.add("result", new JsonObject());
            response.add("id", id);
            
            JsonArray content = new JsonArray();
            JsonObject textContent = new JsonObject();
            textContent.addProperty("type", "text");
            textContent.addProperty("text", "PDF generated successfully for story: " + storyId);
            content.add(textContent);
            
            JsonObject dataContent = new JsonObject();
            dataContent.addProperty("type", "resource");
            dataContent.addProperty("resource", "pdf://" + storyId);
            dataContent.addProperty("mimeType", "application/pdf");
            dataContent.addProperty("text", base64Pdf);
            content.add(dataContent);
            
            response.getAsJsonObject("result").add("content", content);
            response.getAsJsonObject("result").addProperty("isError", false);
            
            sendMessage(response);
            
        } catch (Exception e) {
            sendError(id, -32603, "Failed to generate PDF: " + e.getMessage(), null);
        }
    }
    
    private void sendResourcesList(JsonElement id) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("result", new JsonObject());
        response.add("id", id);
        
        JsonArray resources = new JsonArray();
        
        for (Map.Entry<String, StoryData> entry : stories.entrySet()) {
            JsonObject resource = new JsonObject();
            resource.addProperty("uri", "story://" + entry.getKey());
            resource.addProperty("name", "Story: " + entry.getValue().getPrompt());
            resource.addProperty("description", "Generated story with " + entry.getValue().getImageUrls().size() + " images");
            resources.add(resource);
        }
        
        response.getAsJsonObject("result").add("resources", resources);
        sendMessage(response);
    }
    
    private void handleResourceRead(JsonObject message, JsonElement id) {
        JsonObject params = message.getAsJsonObject("params");
        String uri = params.get("uri").getAsString();
        
        if (uri.startsWith("story://")) {
            String storyId = uri.substring(8);
            StoryData storyData = stories.get(storyId);
            
            if (storyData == null) {
                sendError(id, -32602, "Story not found", null);
                return;
            }
            
            JsonObject response = new JsonObject();
            response.addProperty("jsonrpc", "2.0");
            response.add("result", new JsonObject());
            response.add("id", id);
            
            JsonArray contents = new JsonArray();
            JsonObject content = new JsonObject();
            content.addProperty("uri", uri);
            content.addProperty("mimeType", "text/plain");
            content.addProperty("text", "Prompt: " + storyData.getPrompt() + "\n\nStory:\n" + storyData.getStory());
            contents.add(content);
            
            response.getAsJsonObject("result").add("contents", contents);
            sendMessage(response);
            
        } else {
            sendError(id, -32602, "Resource not found", null);
        }
    }
    
    private void sendError(JsonElement id, int code, String message, Object data) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("error", new JsonObject());
        response.add("id", id);
        
        response.getAsJsonObject("error").addProperty("code", code);
        response.getAsJsonObject("error").addProperty("message", message);
        if (data != null) {
            response.getAsJsonObject("error").addProperty("data", data.toString());
        }
        
        sendMessage(response);
    }
    
    private void sendMessage(JsonObject message) {
        writer.println(gson.toJson(message));
        writer.flush();
    }
    
    // Story generation methods (reused from original implementation)
    private String generateStory(String userPrompt, String apiKey) throws Exception {
        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", OPENAI_MODEL);
        requestBody.addProperty("max_tokens", 1000);
        requestBody.addProperty("temperature", 0.8);
        
        JsonArray messages = new JsonArray();
        
        JsonObject systemMessage = new JsonObject();
        systemMessage.addProperty("role", "system");
        systemMessage.addProperty("content", "You are a children's book writer. Create engaging, age-appropriate stories for children ages 4-8. " +
            "Your stories should be positive, educational, and include clear moral lessons. " +
            "Include 2-3 [Image of: description] placeholders throughout the story to indicate where illustrations should go. " +
            "Keep the story between 200-400 words. Make it fun and memorable!");
        
        JsonObject userMessage = new JsonObject();
        userMessage.addProperty("role", "user");
        userMessage.addProperty("content", userPrompt);
        
        messages.add(systemMessage);
        messages.add(userMessage);
        requestBody.add("messages", messages);
        
        JsonObject response = makeOpenAIRequest(OPENAI_CHAT_ENDPOINT, requestBody, "POST", apiKey);
        
        if (response.has("error")) {
            throw new RuntimeException("API request failed with code " + response.get("error").getAsJsonObject().get("code").getAsInt() + 
                ": " + response.get("error").getAsJsonObject().get("message").getAsString());
        }
        
        return response.getAsJsonArray("choices").get(0).getAsJsonObject()
            .getAsJsonObject("message").get("content").getAsString();
    }
    
    private java.util.List<String> extractImagePrompts(String story) {
        java.util.List<String> prompts = new ArrayList<>();
        Pattern pattern = Pattern.compile("\\[Image of:([^\\]]+)\\]");
        Matcher matcher = pattern.matcher(story);
        
        while (matcher.find()) {
            prompts.add(matcher.group(1).trim());
        }
        
        return prompts;
    }
    
    private String generateImage(String prompt, String apiKey) throws Exception {
        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", DALL_E_MODEL);
        requestBody.addProperty("prompt", prompt);
        requestBody.addProperty("n", 1);
        requestBody.addProperty("size", "1024x1024");
        requestBody.addProperty("quality", "standard");
        
        JsonObject response = makeOpenAIRequest(OPENAI_IMAGES_ENDPOINT, requestBody, "POST", apiKey);
        
        if (response.has("error")) {
            System.err.println("Image generation failed: " + response.get("error").getAsJsonObject().get("message").getAsString());
            return null;
        }
        
        return response.getAsJsonArray("data").get(0).getAsJsonObject().get("url").getAsString();
    }
    
    private JsonObject makeOpenAIRequest(String endpoint, JsonObject requestBody, String method, String apiKey) throws Exception {
        URL url = new URL(endpoint);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        
        connection.setRequestMethod(method);
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setRequestProperty("Authorization", "Bearer " + apiKey);
        connection.setDoOutput(true);
        
        try (OutputStream os = connection.getOutputStream()) {
            byte[] input = gson.toJson(requestBody).getBytes(StandardCharsets.UTF_8);
            os.write(input, 0, input.length);
        }
        
        int responseCode = connection.getResponseCode();
        InputStream inputStream = responseCode >= 200 && responseCode < 300 ? 
            connection.getInputStream() : connection.getErrorStream();
        
        try (BufferedReader br = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            StringBuilder response = new StringBuilder();
            String responseLine;
            while ((responseLine = br.readLine()) != null) {
                response.append(responseLine.trim());
            }
            
            return JsonParser.parseString(response.toString()).getAsJsonObject();
        }
    }
    
    private byte[] generatePdf(String story, java.util.List<String> imageUrls, String originalPrompt) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4);
        PdfWriter.getInstance(document, baos);
        
        document.open();
        
        // Add title
        Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 24, BaseColor.DARK_GRAY);
        Paragraph title = new Paragraph("Your Generated Story", titleFont);
        title.setAlignment(Element.ALIGN_CENTER);
        title.setSpacingAfter(20);
        document.add(title);
        
        // Add original prompt
        Font promptFont = FontFactory.getFont(FontFactory.HELVETICA, 12, BaseColor.GRAY);
        promptFont.setStyle(Font.ITALIC);
        Paragraph prompt = new Paragraph("Based on: " + originalPrompt, promptFont);
        prompt.setAlignment(Element.ALIGN_CENTER);
        prompt.setSpacingAfter(30);
        document.add(prompt);
        
        // Process story text and add images
        String processedStory = story;
        int imageIndex = 0;
        
        Pattern pattern = Pattern.compile("\\[Image of:[^\\]]+\\]");
        Matcher matcher = pattern.matcher(story);
        StringBuffer sb = new StringBuffer();
        
        while (matcher.find() && imageIndex < imageUrls.size()) {
            matcher.appendReplacement(sb, Matcher.quoteReplacement(""));
            imageIndex++;
        }
        matcher.appendTail(sb);
        processedStory = sb.toString();
        
        // Add story text
        Font storyFont = FontFactory.getFont(FontFactory.HELVETICA, 14, BaseColor.BLACK);
        Paragraph storyParagraph = new Paragraph(processedStory, storyFont);
        storyParagraph.setSpacingAfter(20);
        document.add(storyParagraph);
        
        // Add images
        for (int i = 0; i < imageUrls.size(); i++) {
            try {
                URL imageUrl = new URL(imageUrls.get(i));
                Image image = Image.getInstance(imageUrl);
                
                // Scale image to fit page width
                float pageWidth = document.getPageSize().getWidth() - document.leftMargin() - document.rightMargin();
                image.scaleToFit(pageWidth, pageWidth * 0.75f);
                image.setAlignment(Element.ALIGN_CENTER);
                image.setSpacingAfter(10);
                
                document.add(image);
                
                // Add image caption if we can extract it from the original story
                String[] storyParts = story.split("\\[Image of:");
                if (storyParts.length > imageIndex + 1) {
                    String caption = storyParts[imageIndex + 1].split("\\]")[0];
                    if (caption != null && !caption.trim().isEmpty()) {
                        Font captionFont = FontFactory.getFont(FontFactory.HELVETICA, 10, BaseColor.GRAY);
                        captionFont.setStyle(Font.ITALIC);
                        Paragraph captionParagraph = new Paragraph("Image: " + caption.trim(), captionFont);
                        captionParagraph.setAlignment(Element.ALIGN_CENTER);
                        captionParagraph.setSpacingAfter(20);
                        document.add(captionParagraph);
                    }
                }
                
                imageIndex++;
                
            } catch (Exception e) {
                System.err.println("Failed to add image " + (i + 1) + ": " + e.getMessage());
            }
        }
        
        document.close();
        return baos.toByteArray();
    }
    
    // Data class for storing story information
    private static class StoryData {
        private final String prompt;
        private final String story;
        private final java.util.List<String> imageUrls;
        
        public StoryData(String prompt, String story, java.util.List<String> imageUrls) {
            this.prompt = prompt;
            this.story = story;
            this.imageUrls = imageUrls;
        }
        
        public String getPrompt() { return prompt; }
        public String getStory() { return story; }
        public java.util.List<String> getImageUrls() { return imageUrls; }
    }
}
