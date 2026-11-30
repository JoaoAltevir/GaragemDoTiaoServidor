package service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import entities.Vaga;

public final class ProtocolUtils {

    public static final Object OPERATION_LOCK = new Object();

    public static final String MSG_INVALID_FIELDS = "Campos obrigatórios ausentes ou inválidos.";
    public static final String MSG_INVALID_SESSION = "Sessão inválida ou expirada. Faça login novamente.";
    public static final String MSG_INTERNAL_ERROR = "Erro interno do servidor. Tente novamente mais tarde.";
    public static final String MSG_INVALID_PLATE = "Placa inválida. Verifique a placa informada.";
    public static final String MSG_VEHICLE_NOT_FOUND_CHECK_PLATE = "Veículo não encontrado. Verifique a placa informada.";
    public static final String MSG_VEHICLE_NOT_PARKED = "O veículo não está estacionado.";

    private static final Pattern SPOT_SPLIT_PATTERN = Pattern.compile("^([A-Za-z]*)(.*)$");
    private static final Pattern DIGITS_ONLY_PATTERN = Pattern.compile("^\\d+$");
    private static final Pattern PLATE_PATTERN = Pattern.compile("^[A-Za-z0-9]{7}$");

    private ProtocolUtils() {}

    public static JsonObject buildResponse(int statusCode, String message, JsonElement data) {
        JsonObject res = new JsonObject();
        res.addProperty("statusCode", statusCode);
        res.addProperty("message", message);
        res.add("data", data == null ? JsonNull.INSTANCE : data);
        return res;
    }

    public static JsonObject buildError(int statusCode, String message) {
        return buildResponse(statusCode, message, JsonNull.INSTANCE);
    }

    public static JsonObject extractDataObject(JsonObject req) {
        if (req == null || !req.has("data") || req.get("data").isJsonNull() || !req.get("data").isJsonObject()) {
            return null;
        }
        return req.getAsJsonObject("data");
    }

    public static boolean hasNonBlankString(JsonObject obj, String key) {
        return getNonBlankString(obj, key) != null;
    }

    public static String getNonBlankString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) {
            return null;
        }
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            return null;
        }
        String value = el.getAsString().trim();
        return value.isEmpty() ? null : value;
    }

    public static String getExactString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) {
            return null;
        }
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            return null;
        }
        return el.getAsString();
    }

    public static Integer getStrictInt(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) {
            return null;
        }
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        try {
            BigDecimal bd = el.getAsBigDecimal();
            return bd.intValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    public static boolean isValidLicensePlate(String plate) {
        return plate != null && PLATE_PATTERN.matcher(plate).matches();
    }

    public static boolean isValidSpotName(String spotName) {
        return spotName != null && spotName.length() >= 1 && spotName.length() <= 4;
    }

    public static boolean isValidType(String type) {
        return "eletrico".equals(type) || "combustao".equals(type);
    }

    public static boolean isValidBrand(String brand) {
        return brand != null && brand.length() >= 1 && brand.length() <= 20;
    }

    /**
     * Ordenação automática de vagas na EP-3:
     * 1) Menor andar (floor);
     * 2) Ordem alfabética das letras (A-Z);
     * 3) Ordem numérica crescente quando as letras forem iguais (ex: A2 antes de A10, AAA1 antes de AAA2).
     */
    public static int compareSpotsForAllocation(Vaga a, Vaga b) {
        int floorCmp = Integer.compare(a.getFloor(), b.getFloor());
        if (floorCmp != 0) {
            return floorCmp;
        }

        String nameA = a.getSpotName() == null ? "" : a.getSpotName();
        String nameB = b.getSpotName() == null ? "" : b.getSpotName();

        Matcher mA = SPOT_SPLIT_PATTERN.matcher(nameA);
        Matcher mB = SPOT_SPLIT_PATTERN.matcher(nameB);
        mA.matches();
        mB.matches();

        String lettersA = mA.group(1);
        String lettersB = mB.group(1);
        String restA = mA.group(2);
        String restB = mB.group(2);

        int letterCmp = lettersA.compareToIgnoreCase(lettersB);
        if (letterCmp != 0) {
            return letterCmp;
        }
        letterCmp = lettersA.compareTo(lettersB);
        if (letterCmp != 0) {
            return letterCmp;
        }

        boolean emptyA = restA.isEmpty();
        boolean emptyB = restB.isEmpty();
        if (emptyA && emptyB) {
            return 0;
        }
        if (emptyA) {
            return -1;
        }
        if (emptyB) {
            return 1;
        }

        boolean numA = DIGITS_ONLY_PATTERN.matcher(restA).matches();
        boolean numB = DIGITS_ONLY_PATTERN.matcher(restB).matches();
        if (numA && numB) {
            int numCmp = Integer.compare(Integer.parseInt(restA), Integer.parseInt(restB));
            if (numCmp != 0) {
                return numCmp;
            }
            return Integer.compare(restA.length(), restB.length());
        }

        int restCmp = restA.compareToIgnoreCase(restB);
        if (restCmp != 0) {
            return restCmp;
        }
        return restA.compareTo(restB);
    }

    /**
     * Regra de cobrança EP-3:
     * - 1 a 15 minutos: R$ 0,00
     * - 16 a 60 minutos: R$ 5,00
     * - Acima de 60 minutos: R$ 5,00 por hora iniciada
     */
    public static BigDecimal calculateParkingFee(int durationMinutes) {
        if (durationMinutes <= 0) {
            throw new IllegalArgumentException("durationMinutes deve ser maior que zero");
        }
        if (durationMinutes <= 15) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        int billedHours = (durationMinutes + 59) / 60;
        return BigDecimal.valueOf(billedHours * 5L).setScale(2, RoundingMode.HALF_UP);
    }

    public static String maskToken(String token) {
        if (token == null || token.isBlank()) {
            return "***";
        }
        if (token.length() <= 8) {
            return "***";
        }
        return token.substring(0, 8) + "...";
    }

    public static String sanitizeJsonForLog(JsonElement element) {
        if (element == null) {
            return "null";
        }
        return sanitizeElement(element).toString();
    }

    private static JsonElement sanitizeElement(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return JsonNull.INSTANCE;
        }
        if (element.isJsonObject()) {
            JsonObject copy = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                String key = entry.getKey();
                JsonElement val = entry.getValue();
                if ("password".equalsIgnoreCase(key)
                        || "oldPassword".equalsIgnoreCase(key)
                        || "newPassword".equalsIgnoreCase(key)) {
                    copy.addProperty(key, "***");
                } else if ("token".equalsIgnoreCase(key) && val != null && val.isJsonPrimitive() && val.getAsJsonPrimitive().isString()) {
                    copy.addProperty(key, maskToken(val.getAsString()));
                } else {
                    copy.add(key, sanitizeElement(val));
                }
            }
            return copy;
        }
        if (element.isJsonArray()) {
            JsonArray arr = new JsonArray();
            for (JsonElement item : element.getAsJsonArray()) {
                arr.add(sanitizeElement(item));
            }
            return arr;
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive prim = element.getAsJsonPrimitive();
            return prim.deepCopy();
        }
        return element.deepCopy();
    }
}
