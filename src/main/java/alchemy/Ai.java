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
    private static final Path RECIPES = FabricLoader.getInstance().getConfigDir().resolve("alchemy-recipes-3.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    static final String ART = """
            "palette":{"a":"#rrggbb"},"pixels":[ровно 16 строк ровно по 16 символов]
            Рисуй как художник Minecraft: "." прозрачно; предмет занимает 12-14 пикселей, по центру,
            оружие и инструменты по диагонали. Тёмный контур в 1 пиксель, свет сверху слева,
            у каждого материала 3 оттенка (свет, основа, тень), всего 6-10 цветов.
            Сначала продумай силуэт, затем проверь, что предмет узнаётся с первого взгляда.""";
    private static final String CRAFT = """
            Ты алхимический стол в Minecraft. Придумай результаты крафта из предметов в сетке 3x3.
            Результат состоит только из положенного: учитывай материалы, состав и расположение.
            Один крафт это один небольшой инженерный шаг. Мощные вещи (телепортация, полёт, оружие)
            требуют сначала деталей и заготовок. Если ничего разумного не выходит, верни [].
            Иначе верни JSON-массив РОВНО из 3 разных объектов и ничего больше:
            {"name":"по-русски","description":"одно короткое предложение",
            """ + ART + "}";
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

    static List<JsonObject> saved(String key) {
        if (!recipes.has(key)) return null;
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : recipes.getAsJsonArray(key)) out.add(e.getAsJsonObject());
        return out;
    }

    static void save(String key, List<JsonObject> results) {
        JsonArray array = new JsonArray();
        results.forEach(array::add);
        recipes.add(key, array);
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
        return chat(grid.startsWith("РАЗБЕРИ") ? CRAFT + """

                Сейчас ты ДЕКОНСТРУКТОР: вместо крафта назови 3 разные составные части одного предмета,
                каждая на шаг проще него (алмаз -> осколок алмаза, вода -> водород). Формат тот же.""" : CRAFT, grid).thenApply(text -> {
            List<JsonObject> out = new ArrayList<>();
            String json = text.substring(text.indexOf('['), text.lastIndexOf(']') + 1);
            for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) out.add(e.getAsJsonObject());
            return out;
        });
    }

    static CompletableFuture<String> careful(String system, String user) {
        return chat(system, user).thenCompose(draft -> chat(system, user + "\nТвой черновик: " + draft
                + "\nСтрого проверь логику, баланс и картинку, исправь недостатки. Формат тот же."));
    }

    static void remember(String line) {
        try {
            Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("alchemy-missing.txt"),
                    line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }

    static CompletableFuture<String> chat(String system, String user) {
        try {
            JsonArray messages = new JsonArray();
            messages.add(message("system", system));
            messages.add(message("user", user));
            JsonObject body = new JsonObject();
            body.addProperty("model", config.get("model").getAsString());
            body.addProperty("max_tokens", 32000);
            String url = config.get("url").getAsString();
            if (url.contains("googleapis")) body.addProperty("reasoning_effort", "medium");
            body.add("messages", messages);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(240))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + config.get("key").getAsString())
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            return send(request, 3);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private static CompletableFuture<String> send(HttpRequest request, int tries) {
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenCompose(r -> {
            if (r.statusCode() == 503 && tries > 1)
                return CompletableFuture.supplyAsync(() -> 0,
                                CompletableFuture.delayedExecutor(5, java.util.concurrent.TimeUnit.SECONDS))
                        .thenCompose(x -> send(request, tries - 1));
            if (r.statusCode() != 200)
                return CompletableFuture.failedFuture(new RuntimeException(r.statusCode() == 429
                        ? "кончился лимит запросов Google. Подождите или смените модель."
                        : "HTTP " + r.statusCode()));
            return CompletableFuture.completedFuture(JsonParser.parseString(r.body()).getAsJsonObject()
                    .getAsJsonArray("choices").get(0).getAsJsonObject()
                    .getAsJsonObject("message").get("content").getAsString());
        });
    }
}
