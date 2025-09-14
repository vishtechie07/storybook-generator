package com.example.mcp;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/**
 * Web UI Server that acts as a client to the MCP Server
 * 
 * This server provides a web interface that communicates with the MCP server
 * to generate stories and create PDFs.
 */
public class WebUIServer {
    
    private static final int PORT = 8080;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, StoryData> stories = new HashMap<>();
    
    public static void main(String[] args) {
        new WebUIServer().start();
    }
    
    public void start() {
        try {
            com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress(PORT), 0);
            
            // Register handlers
        server.createContext("/", new RootHandler());
        server.createContext("/generate", new GenerateHandler());
        server.createContext("/pdf", new PdfHandler());
        server.createContext("/history", new HistoryHandler());
            
            server.setExecutor(executor);
            server.start();
            
            System.out.println("Web UI Server started on port " + PORT);
            System.out.println("Open your browser and navigate to: http://localhost:" + PORT);
            System.out.println("Note: This web UI communicates with the MCP server for story generation");
            
        } catch (IOException e) {
            System.err.println("Failed to start web server: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * RootHandler serves the main HTML form for story input
     */
    private class RootHandler implements com.sun.net.httpserver.HttpHandler {
        @Override
        public void handle(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
            String html = generateMainPage();
            sendResponse(exchange, html, "text/html; charset=utf-8");
        }
    }
    
    /**
     * GenerateHandler processes story generation requests via MCP server
     */
    private class GenerateHandler implements com.sun.net.httpserver.HttpHandler {
        @Override
        public void handle(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
            try {
                java.net.URI requestURI = exchange.getRequestURI();
                String query = requestURI.getQuery();
                
                if (query == null || (!query.contains("prompt=") || !query.contains("apiKey="))) {
                    String errorHtml = generateErrorPage("Missing required parameters (API key or prompt)");
                    sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
                    return;
                }
                
                // Extract API key and prompt from query string
                String apiKey = extractParameterFromQuery(query, "apiKey");
                String prompt = extractParameterFromQuery(query, "prompt");
                
                if (apiKey == null || apiKey.trim().isEmpty()) {
                    String errorHtml = generateErrorPage("API key cannot be empty");
                    sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
                    return;
                }
                
                if (prompt == null || prompt.trim().isEmpty()) {
                    String errorHtml = generateErrorPage("Prompt cannot be empty");
                    sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
                    return;
                }
                
                // Generate story directly (combining MCP functionality)
                StoryGenerator generator = new StoryGenerator();
                StoryResult result = generator.generateStory(prompt, apiKey);
                
                if (result.isError()) {
                    String errorHtml = generateErrorPage("Failed to generate story: " + result.getErrorMessage());
                    sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
                    return;
                }
                
                String storyId = result.getStoryId();
                String storyContent = result.getStory();
                List<String> imageUrls = result.getImageUrls();
                
                // Generate HTML response with story
                String html = generateStoryHtml(storyContent, storyId, prompt, apiKey, imageUrls);
                sendResponse(exchange, html, "text/html; charset=utf-8");
                
            } catch (Exception e) {
                String errorHtml = generateErrorPage("Server error during story generation: " + e.getMessage());
                sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
            }
        }
    }
    
    /**
     * PdfHandler generates PDF versions of stories via MCP server
     */
    private class PdfHandler implements com.sun.net.httpserver.HttpHandler {
        @Override
        public void handle(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
            try {
                java.net.URI requestURI = exchange.getRequestURI();
                String query = requestURI.getQuery();
                
                if (query == null || (!query.contains("storyId="))) {
                    String errorHtml = generateErrorPage("Missing story ID for PDF generation");
                    sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
                    return;
                }
                
                String storyId = extractParameterFromQuery(query, "storyId");
                
                if (storyId == null || storyId.trim().isEmpty()) {
                    String errorHtml = generateErrorPage("Story ID cannot be empty");
                    sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
                    return;
                }
                
                // Generate PDF directly
                System.out.println("PDF generation requested for storyId: " + storyId);
                StoryData storyData = WebUIServer.this.stories.get(storyId);
                if (storyData == null) {
                    System.err.println("Story not found in main stories map: " + storyId);
                    String errorHtml = generateErrorPage("Story not found: " + storyId);
                    sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
                    return;
                }
                
                StoryGenerator generator = new StoryGenerator();
                byte[] pdfBytes = generator.createPdf(storyData.getStory(), storyData.getImageUrls(), storyData.getPrompt());
                
                System.out.println("PDF generation result - bytes: " + (pdfBytes != null ? pdfBytes.length : "null"));
                
                if (pdfBytes == null) {
                    String errorHtml = generateErrorPage("Failed to generate PDF for story: " + storyId);
                    sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
                    return;
                }
                
                exchange.getResponseHeaders().set("Content-Type", "application/pdf");
                exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"story.pdf\"");
                exchange.sendResponseHeaders(200, pdfBytes.length);
                
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(pdfBytes);
                }
                
            } catch (Exception e) {
                String errorHtml = generateErrorPage("Server error during PDF generation: " + e.getMessage());
                sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
            }
        }
    }
    
    /**
     * HistoryHandler displays the story history page
     */
    private class HistoryHandler implements com.sun.net.httpserver.HttpHandler {
        @Override
        public void handle(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
            try {
                String html = generateHistoryPage();
                sendResponse(exchange, html, "text/html; charset=utf-8");
            } catch (Exception e) {
                String errorHtml = generateErrorPage("Error loading story history: " + e.getMessage());
                sendResponse(exchange, errorHtml, "text/html; charset=utf-8");
            }
        }
    }
    
    
    /**
     * Extracts a parameter from the query string
     */
    private String extractParameterFromQuery(String query, String paramName) {
        try {
            String[] pairs = query.split("&");
            for (String pair : pairs) {
                String[] keyValue = pair.split("=", 2);
                if (keyValue.length == 2 && keyValue[0].equals(paramName)) {
                    return java.net.URLDecoder.decode(keyValue[1], StandardCharsets.UTF_8);
                }
            }
        } catch (Exception e) {
            System.err.println("Error parsing query string: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * Sends HTTP response
     */
    private void sendResponse(com.sun.net.httpserver.HttpExchange exchange, String response, String contentType) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        byte[] responseBytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, responseBytes.length);
        
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(responseBytes);
        }
    }
    
    /**
     * Generates the main HTML page
     */
    private String generateMainPage() {
        return "<!DOCTYPE html>\n" +
            "<html lang=\"en\">\n" +
            "<head>\n" +
            "    <meta charset=\"UTF-8\">\n" +
            "    <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
            "    <title>Story Generator - MCP Web UI</title>\n" +
            "    <script src=\"https://cdn.tailwindcss.com\"></script>\n" +
            "</head>\n" +
            "<body class=\"bg-gradient-to-br from-purple-400 via-pink-500 to-red-500 min-h-screen\">\n" +
            "    <div class=\"container mx-auto px-4 py-8\">\n" +
            "        <div class=\"max-w-4xl mx-auto\">\n" +
            "            <div class=\"bg-white rounded-lg shadow-2xl p-8\">\n" +
            "                <div class=\"text-center mb-8\">\n" +
            "                    <h1 class=\"text-4xl font-bold text-gray-800 mb-2\">Story Generator</h1>\n" +
            "                    <p class=\"text-lg text-gray-600\">Powered by MCP Server & AI</p>\n" +
            "                </div>\n" +
            "                \n" +
            "                <form action=\"/generate\" method=\"GET\" class=\"space-y-6\">\n" +
            "                    <div>\n" +
            "                        <label for=\"apiKey\" class=\"block text-sm font-medium text-gray-700 mb-2\">\n" +
            "                            OpenAI API Key\n" +
            "                        </label>\n" +
            "                        <input \n" +
            "                            type=\"password\" \n" +
            "                            id=\"apiKey\" \n" +
            "                            name=\"apiKey\" \n" +
            "                            class=\"w-full px-4 py-3 border border-gray-300 rounded-lg focus:ring-2 focus:ring-purple-500 focus:border-transparent\"\n" +
            "                            placeholder=\"Enter your OpenAI API key (sk-...)\"\n" +
            "                            required\n" +
            "                        >\n" +
            "                        <p class=\"text-xs text-gray-500 mt-1\">Your API key is used only for this request and is not stored</p>\n" +
            "                    </div>\n" +
            "                    \n" +
            "                    <div>\n" +
            "                        <label for=\"prompt\" class=\"block text-sm font-medium text-gray-700 mb-2\">\n" +
            "                            Story Prompt\n" +
            "                        </label>\n" +
            "                        <textarea \n" +
            "                            id=\"prompt\" \n" +
            "                            name=\"prompt\" \n" +
            "                            rows=\"4\" \n" +
            "                            class=\"w-full px-4 py-3 border border-gray-300 rounded-lg focus:ring-2 focus:ring-purple-500 focus:border-transparent\"\n" +
            "                            placeholder=\"Describe the story you want to create (e.g., 'A brave little mouse who wants to be a knight')\"\n" +
            "                            required\n" +
            "                        ></textarea>\n" +
            "                    </div>\n" +
            "                    \n" +
            "                    <button \n" +
            "                        type=\"submit\" \n" +
            "                        class=\"w-full bg-gradient-to-r from-purple-500 to-pink-500 text-white font-bold py-4 px-6 rounded-lg hover:from-purple-600 hover:to-pink-600 transform hover:scale-105 transition duration-200 shadow-lg\"\n" +
            "                    >\n" +
            "                        Generate Story with AI\n" +
            "                    </button>\n" +
            "                </form>\n" +
            "                \n" +
            "                <div class=\"mt-8 text-center\">\n" +
            "                    <a href=\"/history\" class=\"inline-block bg-gray-500 hover:bg-gray-600 text-white font-bold py-2 px-4 rounded-lg transition duration-200 mb-4\">\n" +
            "                        View Story History\n" +
            "                    </a>\n" +
            "                    <div class=\"text-sm text-gray-500\">\n" +
            "                        <p>This web UI communicates with the MCP server to generate stories</p>\n" +
            "                        <p>Stories are created using OpenAI GPT-3.5-turbo and DALL-E 3</p>\n" +
            "                    </div>\n" +
            "                </div>\n" +
            "            </div>\n" +
            "        </div>\n" +
            "    </div>\n" +
            "</body>\n" +
            "</html>";
    }
    
    /**
     * Generates the story history page with localStorage integration
     */
    private String generateHistoryPage() {
        return "<!DOCTYPE html>\n" +
            "<html lang=\"en\">\n" +
            "<head>\n" +
            "    <meta charset=\"UTF-8\">\n" +
            "    <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
            "    <title>Story History - MCP Web UI</title>\n" +
            "    <script src=\"https://cdn.tailwindcss.com\"></script>\n" +
            "</head>\n" +
            "<body class=\"bg-gradient-to-br from-purple-400 via-pink-500 to-red-500 min-h-screen\">\n" +
            "    <div class=\"container mx-auto px-4 py-8\">\n" +
            "        <div class=\"max-w-6xl mx-auto\">\n" +
            "            <div class=\"bg-white rounded-lg shadow-2xl p-8\">\n" +
            "                <div class=\"text-center mb-8\">\n" +
            "                    <h1 class=\"text-4xl font-bold text-gray-800 mb-2\">Story History</h1>\n" +
            "                    <p class=\"text-lg text-gray-600\">Your generated stories in this browser session</p>\n" +
            "                </div>\n" +
            "                \n" +
            "                <div class=\"mb-6 text-center\">\n" +
            "                    <a href=\"/\" class=\"inline-block bg-gradient-to-r from-purple-500 to-pink-500 text-white font-bold py-2 px-6 rounded-lg hover:from-purple-600 hover:to-pink-600 transform hover:scale-105 transition duration-200 shadow-lg mr-4\">\n" +
            "                        Create New Story\n" +
            "                    </a>\n" +
            "                    <button onclick=\"clearHistory()\" class=\"inline-block bg-red-500 hover:bg-red-600 text-white font-bold py-2 px-6 rounded-lg transition duration-200\">\n" +
            "                        Clear History\n" +
            "                    </button>\n" +
            "                </div>\n" +
            "                \n" +
            "                <div id=\"storyList\" class=\"space-y-4\">\n" +
            "                    <!-- Stories will be loaded here -->\n" +
            "                </div>\n" +
            "                \n" +
            "                <div id=\"noStories\" class=\"text-center py-12 hidden\">\n" +
            "                    <div class=\"text-gray-400 text-6xl mb-4\">📚</div>\n" +
            "                    <h3 class=\"text-xl text-gray-600 mb-2\">No stories yet</h3>\n" +
            "                    <p class=\"text-gray-500 mb-4\">Create your first story to see it here!</p>\n" +
            "                    <a href=\"/\" class=\"inline-block bg-gradient-to-r from-purple-500 to-pink-500 text-white font-bold py-2 px-6 rounded-lg hover:from-purple-600 hover:to-pink-600 transform hover:scale-105 transition duration-200 shadow-lg\">\n" +
            "                        Create Your First Story\n" +
            "                    </a>\n" +
            "                </div>\n" +
            "            </div>\n" +
            "        </div>\n" +
            "    </div>\n" +
            "    \n" +
            "    <script>\n" +
            "        function loadStoryHistory() {\n" +
            "            const stories = JSON.parse(localStorage.getItem('storyHistory') || '[]');\n" +
            "            const storyList = document.getElementById('storyList');\n" +
            "            const noStories = document.getElementById('noStories');\n" +
            "            \n" +
            "            if (stories.length === 0) {\n" +
            "                storyList.style.display = 'none';\n" +
            "                noStories.classList.remove('hidden');\n" +
            "                return;\n" +
            "            }\n" +
            "            \n" +
            "            storyList.style.display = 'block';\n" +
            "            noStories.classList.add('hidden');\n" +
            "            \n" +
            "            // Sort stories by date (newest first)\n" +
            "            stories.sort((a, b) => new Date(b.timestamp) - new Date(a.timestamp));\n" +
            "            \n" +
            "            storyList.innerHTML = stories.map(story => `\n" +
            "                <div class=\"bg-gray-50 rounded-lg p-6 border border-gray-200 hover:shadow-lg transition duration-200\">\n" +
            "                    <div class=\"flex justify-between items-start mb-3\">\n" +
            "                        <h3 class=\"text-lg font-semibold text-gray-800\">${escapeHtml(story.title)}</h3>\n" +
            "                        <span class=\"text-sm text-gray-500\">${new Date(story.timestamp).toLocaleString()}</span>\n" +
            "                    </div>\n" +
            "                    <p class=\"text-gray-600 mb-3\"><strong>Prompt:</strong> ${escapeHtml(story.prompt)}</p>\n" +
            "                    <p class=\"text-sm text-gray-700 mb-4 line-clamp-2\">${escapeHtml(story.story.substring(0, 200))}${story.story.length > 200 ? '...' : ''}</p>\n" +
            "                    <div class=\"flex space-x-3\">\n" +
            "                        <a href=\"/pdf?storyId=${story.storyId}\" class=\"inline-block bg-green-500 hover:bg-green-600 text-white font-bold py-2 px-4 rounded-lg transition duration-200\">\n" +
            "                            Download PDF\n" +
            "                        </a>\n" +
            "                        <button onclick=\"removeStory('${story.storyId}')\" class=\"inline-block bg-red-500 hover:bg-red-600 text-white font-bold py-2 px-4 rounded-lg transition duration-200\">\n" +
            "                            Remove\n" +
            "                        </button>\n" +
            "                    </div>\n" +
            "                </div>\n" +
            "            `).join('');\n" +
            "        }\n" +
            "        \n" +
            "        function clearHistory() {\n" +
            "            if (confirm('Are you sure you want to clear all story history? This cannot be undone.')) {\n" +
            "                localStorage.removeItem('storyHistory');\n" +
            "                loadStoryHistory();\n" +
            "            }\n" +
            "        }\n" +
            "        \n" +
            "        function removeStory(storyId) {\n" +
            "            if (confirm('Are you sure you want to remove this story from history?')) {\n" +
            "                const stories = JSON.parse(localStorage.getItem('storyHistory') || '[]');\n" +
            "                const filteredStories = stories.filter(s => s.storyId !== storyId);\n" +
            "                localStorage.setItem('storyHistory', JSON.stringify(filteredStories));\n" +
            "                loadStoryHistory();\n" +
            "            }\n" +
            "        }\n" +
            "        \n" +
            "        function escapeHtml(text) {\n" +
            "            const div = document.createElement('div');\n" +
            "            div.textContent = text;\n" +
            "            return div.innerHTML;\n" +
            "        }\n" +
            "        \n" +
            "        // Load history when page loads\n" +
            "        document.addEventListener('DOMContentLoaded', loadStoryHistory);\n" +
            "    </script>\n" +
            "</body>\n" +
            "</html>";
    }
    
    /**
     * Generates the story display HTML page
     */
    private String generateStoryHtml(String storyContent, String storyId, String originalPrompt, String apiKey, List<String> imageUrls) {
        return "<!DOCTYPE html>\n" +
            "<html lang=\"en\">\n" +
            "<head>\n" +
            "    <meta charset=\"UTF-8\">\n" +
            "    <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
            "    <title>Your Generated Story</title>\n" +
            "    <script src=\"https://cdn.tailwindcss.com\"></script>\n" +
            "</head>\n" +
            "<body class=\"bg-gradient-to-br from-purple-400 via-pink-500 to-red-500 min-h-screen\">\n" +
            "    <div class=\"container mx-auto px-4 py-8\">\n" +
            "        <div class=\"max-w-4xl mx-auto\">\n" +
            "            <div class=\"bg-white rounded-lg shadow-2xl p-8\">\n" +
            "                <div class=\"text-center mb-8\">\n" +
            "                    <h1 class=\"text-3xl font-bold text-gray-800 mb-2\">Your Generated Story</h1>\n" +
            "                    <p class=\"text-lg text-gray-600\">Story ID: " + storyId + "</p>\n" +
            "                </div>\n" +
            "                \n" +
            "                <div class=\"prose prose-lg max-w-none mb-8\">\n" +
            "                    <div class=\"bg-gray-50 p-6 rounded-lg mb-6\">\n" +
            "                        <h3 class=\"text-lg font-semibold text-gray-700 mb-2\">Original Prompt:</h3>\n" +
            "                        <p class=\"text-gray-600 italic\">" + escapeHtml(originalPrompt) + "</p>\n" +
            "                    </div>\n" +
            "                    \n" +
            "                    <div class=\"story-content\">\n" +
            "                        <div class=\"prose prose-lg max-w-none\">" + processStoryWithImages(storyContent, imageUrls) + "</div>\n" +
            "                    </div>\n" +
            "                </div>\n" +
            "                \n" +
            "                <div class=\"mt-12 text-center\">\n" +
            "                    <a href=\"/\" class=\"inline-block bg-gradient-to-r from-purple-500 to-pink-500 text-white font-bold py-3 px-6 rounded-lg hover:from-purple-600 hover:to-pink-600 transform hover:scale-105 transition duration-200 shadow-lg mr-4\">\n" +
            "                        Create Another Story\n" +
            "                    </a>\n" +
            "                    <a href=\"/history\" class=\"inline-block bg-gray-500 hover:bg-gray-600 text-white font-bold py-3 px-6 rounded-lg transition duration-200 shadow-lg mr-4\">\n" +
            "                        View Story History\n" +
            "                    </a>\n" +
            "                    <button onclick=\"downloadPdf()\" class=\"inline-block bg-gradient-to-r from-blue-500 to-purple-500 text-white font-bold py-3 px-6 rounded-lg hover:from-blue-600 hover:to-purple-600 transform hover:scale-105 transition duration-200 shadow-lg\">\n" +
            "                        Download PDF\n" +
            "                    </button>\n" +
            "                </div>\n" +
            "            </div>\n" +
            "        </div>\n" +
            "    </div>\n" +
            "    \n" +
            "    <script>\n" +
            "        function downloadPdf() {\n" +
            "            const storyId = '" + storyId + "';\n" +
            "            const pdfUrl = '/pdf?storyId=' + encodeURIComponent(storyId);\n" +
            "            \n" +
            "            const link = document.createElement('a');\n" +
            "            link.href = pdfUrl;\n" +
            "            link.download = 'story.pdf';\n" +
            "            document.body.appendChild(link);\n" +
            "            link.click();\n" +
            "            document.body.removeChild(link);\n" +
            "        }\n" +
            "        \n" +
            "        // Story data embedded from server\n" +
            "        const serverStoryData = " + new Gson().toJson(new StoryData(originalPrompt, storyContent, imageUrls)) + ";\n" +
            "        \n" +
            "        // Save story to localStorage when page loads\n" +
            "        document.addEventListener('DOMContentLoaded', function() {\n" +
            "            try {\n" +
            "                const storyData = {\n" +
            "                    storyId: '" + escapeHtml(storyId) + "',\n" +
            "                    title: extractStoryTitle(serverStoryData.story),\n" +
            "                    prompt: serverStoryData.prompt,\n" +
            "                    story: serverStoryData.story,\n" +
            "                    timestamp: new Date().toISOString()\n" +
            "                };\n" +
            "                \n" +
            "                // Get existing stories\n" +
            "                let stories = JSON.parse(localStorage.getItem('storyHistory') || '[]');\n" +
            "                \n" +
            "                // Remove any existing story with the same ID\n" +
            "                stories = stories.filter(s => s.storyId !== storyData.storyId);\n" +
            "                \n" +
            "                // Add new story\n" +
            "                stories.push(storyData);\n" +
            "                \n" +
            "                // Save back to localStorage\n" +
            "                localStorage.setItem('storyHistory', JSON.stringify(stories));\n" +
            "                \n" +
            "                console.log('Story saved to history:', storyData.storyId);\n" +
            "                console.log('Total stories in history:', stories.length);\n" +
            "            } catch (error) {\n" +
            "                console.error('Error saving story to history:', error);\n" +
            "            }\n" +
            "        });\n" +
            "        \n" +
            "        function extractStoryTitle(storyText) {\n" +
            "            // Try to extract title from first line or use prompt as fallback\n" +
            "            const lines = storyText.split('\\n');\n" +
            "            const firstLine = lines[0].trim();\n" +
            "            if (firstLine.length > 0 && firstLine.length < 100) {\n" +
            "                return firstLine;\n" +
            "            }\n" +
            "            return 'Generated Story';\n" +
            "        }\n" +
            "    </script>\n" +
            "</body>\n" +
            "</html>";
    }
    
    /**
     * Generates error page HTML
     */
    private String generateErrorPage(String errorMessage) {
        return "<!DOCTYPE html>\n" +
            "<html lang=\"en\">\n" +
            "<head>\n" +
            "    <meta charset=\"UTF-8\">\n" +
            "    <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
            "    <title>Error - Story Generator</title>\n" +
            "    <script src=\"https://cdn.tailwindcss.com\"></script>\n" +
            "</head>\n" +
            "<body class=\"bg-gradient-to-br from-red-400 via-pink-500 to-purple-500 min-h-screen\">\n" +
            "    <div class=\"container mx-auto px-4 py-8\">\n" +
            "        <div class=\"max-w-2xl mx-auto\">\n" +
            "            <div class=\"bg-white rounded-lg shadow-2xl p-8 text-center\">\n" +
            "                <div class=\"text-red-500 text-6xl mb-4\">!</div>\n" +
            "                <h1 class=\"text-3xl font-bold text-gray-800 mb-4\">Oops! Something went wrong</h1>\n" +
            "                <p class=\"text-lg text-gray-600 mb-6\">" + escapeHtml(errorMessage) + "</p>\n" +
            "                <a href=\"/\" class=\"inline-block bg-gradient-to-r from-purple-500 to-pink-500 text-white font-bold py-3 px-6 rounded-lg hover:from-purple-600 hover:to-pink-600 transform hover:scale-105 transition duration-200 shadow-lg\">\n" +
            "                    Back to Home\n" +
            "                </a>\n" +
            "            </div>\n" +
            "        </div>\n" +
            "    </div>\n" +
            "</body>\n" +
            "</html>";
    }
    
    /**
     * Processes story content to replace image placeholders with actual image tags
     */
    private String processStoryWithImages(String storyContent, List<String> imageUrls) {
        if (storyContent == null || imageUrls == null) {
            return escapeHtml(storyContent);
        }
        
        // First, escape the entire story content for safety
        String escapedStory = escapeHtml(storyContent);
        
        // Now replace [Image of: description] with actual img tags
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("\\[Image of:([^\\]]+)\\]");
        java.util.regex.Matcher matcher = pattern.matcher(escapedStory);
        StringBuffer sb = new StringBuffer();
        int imageIndex = 0;
        
        while (matcher.find() && imageIndex < imageUrls.size()) {
            String imageDescription = matcher.group(1); // Already escaped by escapeHtml
            String imageUrl = imageUrls.get(imageIndex);
            
            // Create the image tag with properly escaped attributes
            String imageTag = "<div class=\"my-6 text-center\">" +
                "<img src=\"" + imageUrl + "\" alt=\"" + imageDescription + "\" " +
                "class=\"max-w-full h-auto rounded-lg shadow-lg mx-auto\" style=\"max-width: 600px;\">" +
                "<p class=\"text-sm text-gray-500 mt-2 italic\">" + imageDescription + "</p>" +
                "</div>";
            
            matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(imageTag));
            imageIndex++;
        }
        matcher.appendTail(sb);
        String processedStory = sb.toString();
        
        // Convert line breaks to HTML
        processedStory = processedStory.replace("\n", "<br>");
        
        return processedStory;
    }
    
    /**
     * Escapes HTML special characters
     */
    private String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;")
                  .replace("<", "&lt;")
                  .replace(">", "&gt;")
                  .replace("\"", "&quot;")
                  .replace("'", "&#39;");
    }
    
    /**
     * Story Generator class that combines MCP functionality
     */
    private class StoryGenerator {
        private static final String OPENAI_CHAT_ENDPOINT = "https://api.openai.com/v1/chat/completions";
        private static final String OPENAI_IMAGES_ENDPOINT = "https://api.openai.com/v1/images/generations";
        private static final String OPENAI_MODEL = "gpt-3.5-turbo";
        private static final String DALL_E_MODEL = "dall-e-3";
        
        private final Gson gson = new Gson();
        private int storyCounter = 1;
        
        public StoryResult generateStory(String prompt, String apiKey) {
            try {
                // Generate story using OpenAI
                String story = generateStoryText(prompt, apiKey);
                
                // Extract image prompts and generate images
                List<String> imagePrompts = extractImagePrompts(story);
                List<String> imageUrls = new ArrayList<>();
                
                for (String imagePrompt : imagePrompts) {
                    String imageUrl = generateImage(imagePrompt, apiKey);
                    if (imageUrl != null) {
                        imageUrls.add(imageUrl);
                    }
                }
                
                // Store story data
                String storyId = "story_" + storyCounter++;
                StoryData storyData = new StoryData(prompt, story, imageUrls);
                WebUIServer.this.stories.put(storyId, storyData);
                
                return new StoryResult(false, "", storyId, story, imageUrls);
                
            } catch (Exception e) {
                return new StoryResult(true, e.getMessage(), null, null, null);
            }
        }
        
        public byte[] generatePdf(String storyId) {
            try {
                System.out.println("StoryGenerator.generatePdf called for storyId: " + storyId);
                StoryData storyData = WebUIServer.this.stories.get(storyId);
                if (storyData == null) {
                    System.err.println("StoryData not found for storyId: " + storyId);
                    return null;
                }
                
                System.out.println("Found story data - story length: " + storyData.getStory().length());
                System.out.println("Image URLs count: " + storyData.getImageUrls().size());
                
                byte[] pdfBytes = createPdf(storyData.getStory(), storyData.getImageUrls(), storyData.getPrompt());
                System.out.println("createPdf returned: " + (pdfBytes != null ? pdfBytes.length + " bytes" : "null"));
                return pdfBytes;
                
            } catch (Exception e) {
                System.err.println("Error generating PDF: " + e.getMessage());
                e.printStackTrace();
                return null;
            }
        }
        
        private String generateStoryText(String userPrompt, String apiKey) throws Exception {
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
        
        private List<String> extractImagePrompts(String story) {
            List<String> prompts = new ArrayList<>();
            java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("\\[Image of:([^\\]]+)\\]");
            java.util.regex.Matcher matcher = pattern.matcher(story);
            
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
            java.net.URL url = new java.net.URL(endpoint);
            java.net.HttpURLConnection connection = (java.net.HttpURLConnection) url.openConnection();
            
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
        
        public byte[] createPdf(String story, List<String> imageUrls, String originalPrompt) throws Exception {
            System.out.println("createPdf called - story length: " + story.length() + ", imageUrls: " + imageUrls.size());
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            com.itextpdf.text.Document document = null;
            
            try {
                document = new com.itextpdf.text.Document(com.itextpdf.text.PageSize.A4, 50, 50, 50, 50);
                com.itextpdf.text.pdf.PdfWriter.getInstance(document, baos);
                
                document.open();
                
                // Add title
                com.itextpdf.text.Font titleFont = com.itextpdf.text.FontFactory.getFont(com.itextpdf.text.FontFactory.HELVETICA_BOLD, 24, com.itextpdf.text.BaseColor.DARK_GRAY);
                com.itextpdf.text.Paragraph title = new com.itextpdf.text.Paragraph("Your Generated Story", titleFont);
                title.setAlignment(com.itextpdf.text.Element.ALIGN_CENTER);
                title.setSpacingAfter(20);
                document.add(title);
                
                // Add original prompt
                com.itextpdf.text.Font promptFont = com.itextpdf.text.FontFactory.getFont(com.itextpdf.text.FontFactory.HELVETICA, 12, com.itextpdf.text.BaseColor.GRAY);
                promptFont.setStyle(com.itextpdf.text.Font.ITALIC);
                com.itextpdf.text.Paragraph prompt = new com.itextpdf.text.Paragraph("Based on: " + originalPrompt, promptFont);
                prompt.setAlignment(com.itextpdf.text.Element.ALIGN_CENTER);
                prompt.setSpacingAfter(30);
                document.add(prompt);
                
                // Process story text - remove image placeholders and split into paragraphs
                String processedStory = story.replaceAll("\\[Image of:[^\\]]+\\]", "");
                
                // Split story into paragraphs and add them
                String[] paragraphs = processedStory.split("\n\n");
                com.itextpdf.text.Font storyFont = com.itextpdf.text.FontFactory.getFont(com.itextpdf.text.FontFactory.HELVETICA, 14, com.itextpdf.text.BaseColor.BLACK);
                
                for (String paragraph : paragraphs) {
                    if (paragraph.trim().length() > 0) {
                        com.itextpdf.text.Paragraph storyParagraph = new com.itextpdf.text.Paragraph(paragraph.trim(), storyFont);
                        storyParagraph.setSpacingAfter(15);
                        document.add(storyParagraph);
                    }
                }
                
                // Add images with better error handling
                for (int i = 0; i < imageUrls.size(); i++) {
                    try {
                        java.net.URL imageUrl = new java.net.URL(imageUrls.get(i));
                        
                        // Download image data
                        java.net.HttpURLConnection connection = (java.net.HttpURLConnection) imageUrl.openConnection();
                        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
                        connection.setConnectTimeout(10000);
                        connection.setReadTimeout(10000);
                        
                        if (connection.getResponseCode() == 200) {
                            com.itextpdf.text.Image image = com.itextpdf.text.Image.getInstance(imageUrl);
                            
                            // Scale image to fit page width
                            float pageWidth = document.getPageSize().getWidth() - document.leftMargin() - document.rightMargin();
                            image.scaleToFit(pageWidth, pageWidth * 0.75f);
                            image.setAlignment(com.itextpdf.text.Element.ALIGN_CENTER);
                            image.setSpacingBefore(10);
                            image.setSpacingAfter(20);
                            
                            document.add(image);
                        } else {
                            System.err.println("Failed to download image " + (i + 1) + ": HTTP " + connection.getResponseCode());
                        }
                        
                    } catch (Exception e) {
                        System.err.println("Failed to add image " + (i + 1) + ": " + e.getMessage());
                        // Continue with other images instead of failing completely
                    }
                }
                
            } catch (Exception e) {
                System.err.println("PDF creation error: " + e.getMessage());
                throw e;
            } finally {
                if (document != null && document.isOpen()) {
                    document.close();
                }
            }
            
            return baos.toByteArray();
        }
    }
    
    // Result classes
    private static class StoryResult {
        private final boolean error;
        private final String errorMessage;
        private final String storyId;
        private final String story;
        private final List<String> imageUrls;
        
        public StoryResult(boolean error, String errorMessage, String storyId, String story, List<String> imageUrls) {
            this.error = error;
            this.errorMessage = errorMessage;
            this.storyId = storyId;
            this.story = story;
            this.imageUrls = imageUrls;
        }
        
        public boolean isError() { return error; }
        public String getErrorMessage() { return errorMessage; }
        public String getStoryId() { return storyId; }
        public String getStory() { return story; }
        public List<String> getImageUrls() { return imageUrls; }
    }
    
    private static class StoryData {
        private final String prompt;
        private final String story;
        private final List<String> imageUrls;
        
        public StoryData(String prompt, String story, List<String> imageUrls) {
            this.prompt = prompt;
            this.story = story;
            this.imageUrls = imageUrls;
        }
        
        public String getPrompt() { return prompt; }
        public String getStory() { return story; }
        public List<String> getImageUrls() { return imageUrls; }
    }
}
