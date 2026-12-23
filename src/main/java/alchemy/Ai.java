package alchemy;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;

final class Ai {
    private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("alchemy.json");
    private static final Path RECIPES = FabricLoader.getInstance().getConfigDir().resolve("alchemy-recipes-2.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final String PROMPT = """
            Ты алхимический стол в Minecraft. Придумай результат крафта из предметов в сетке 3x3.
            Правила логики:
            1. Результат состоит только из того, что положено: учитывай материал, свойства, состав и расположение.
            2. Один крафт это один небольшой инженерный шаг. Сложные вещи требуют нескольких деталей.
            3. Телепортация, измерения, полёт, оружие массового поражения невозможны из пары
               простых материалов: сначала получаются детали, сплавы и заготовки.
            4. Название должно быть понятным, без магии там, где для неё нет причины.
            5. Если ничего разумного не выходит, верни [].
            Ответь только JSON-массивом из 1-3 разных объектов:
            {"name":"по-русски","description":"что это и почему так вышло, одно короткое предложение",
             "palette":{"a":"#rrggbb","b":"#rrggbb"},"pixels":[16 строк по 16 символов]}
            pixels это пиксель-арт предмета в стиле Minecraft: "." прозрачно, буквы из palette.
            Тёмный контур, 3-6 цветов, форма узнаваемая и соответствует названию.""";
    private static JsonObject config, recipes = new JsonObject();

    static void load() {
        try {
            if (!Files.exists(CONFIG)) {
                JsonObject d = new JsonObject();
                d.addProperty("url", "https://api.anthropic.com/v1/chat/completions");
                d.addProperty("key", "ВСТАВЬТЕ_КЛЮЧ");
                d.addProperty("model", "claude-sonnet-5-6");
                Files.writeString(CONFIG, GSON.toJson(d));
            }
            config = JsonParser.parseString(Files.readString(CONFIG)).getAsJsonObject();
            if (Files.exists(RECIPES))
                recipes = JsonParser.parseString(Files.readString(RECIPES)).getAsJsonObject();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    static JsonObject saved(String key) {
        return recipes.getAsJsonObject(key);
    }

    static void save(String key, JsonObject result) {
        recipes.add(key, result);
        try {
            Files.writeString(RECIPES, GSON.toJson(recipes));
        } catch (IOException e) {
            System.err.println("Не удалось сохранить рецепт: " + e);
        }
    }

    private static JsonObject message(String role, String text) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", text);
        return m;
    }

    static CompletableFuture<List<JsonObject>> ask(String grid) {
        try {
            JsonArray messages = new JsonArray();
            messages.add(message("system", PROMPT));
            messages.add(message("user", grid));
            JsonObject body = new JsonObject();
            body.addProperty("model", config.get("model").getAsString());
            body.addProperty("max_tokens", 16000);
            body.add("messages", messages);
            HttpRequest request = HttpRequest.newBuilder(URI.create(config.get("url").getAsString()))
                    .timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + config.get("key").getAsString())
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(r -> {
                if (r.statusCode() != 200)
                    throw new RuntimeException("HTTP " + r.statusCode() + ": " + r.body());
                String text = JsonParser.parseString(r.body()).getAsJsonObject()
                        .getAsJsonArray("choices").get(0).getAsJsonObject()
                        .getAsJsonObject("message").get("content").getAsString();
                String json = text.substring(text.indexOf('['), text.lastIndexOf(']') + 1);
                List<JsonObject> out = new ArrayList<>();
                for (JsonElement e : JsonParser.parseString(json).getAsJsonArray())
                    out.add(e.getAsJsonObject());
                return out;
            });
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }
}
