package service;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import entities.Session;
import entities.SessionUser;
import entities.Vaga;

public class ProtocolUtilsUnitTest {

    @Test
    public void testParkingFeeBoundaries() {
        assertEquals(new BigDecimal("0.00"), ProtocolUtils.calculateParkingFee(1));
        assertEquals(new BigDecimal("0.00"), ProtocolUtils.calculateParkingFee(10));
        assertEquals(new BigDecimal("0.00"), ProtocolUtils.calculateParkingFee(15));
        assertEquals(new BigDecimal("5.00"), ProtocolUtils.calculateParkingFee(16));
        assertEquals(new BigDecimal("5.00"), ProtocolUtils.calculateParkingFee(60));
        assertEquals(new BigDecimal("10.00"), ProtocolUtils.calculateParkingFee(61));
        assertEquals(new BigDecimal("10.00"), ProtocolUtils.calculateParkingFee(70));
        assertEquals(new BigDecimal("10.00"), ProtocolUtils.calculateParkingFee(120));
        assertEquals(new BigDecimal("15.00"), ProtocolUtils.calculateParkingFee(121));
        assertEquals(new BigDecimal("15.00"), ProtocolUtils.calculateParkingFee(180));
        assertEquals(new BigDecimal("20.00"), ProtocolUtils.calculateParkingFee(181));

        assertThrows(IllegalArgumentException.class, () -> ProtocolUtils.calculateParkingFee(0));
        assertThrows(IllegalArgumentException.class, () -> ProtocolUtils.calculateParkingFee(-10));
    }

    @Test
    public void testSpotAllocationPriorityOrdering() {
        List<Vaga> spots = new ArrayList<>(Arrays.asList(
            vaga("A1", 2),
            vaga("B1", 1),
            vaga("AAA2", 1),
            vaga("AAB1", 1),
            vaga("A10", 1),
            vaga("A2", 1),
            vaga("A1", 1),
            vaga("A", 1),
            vaga("AAA1", 1)
        ));

        spots.sort(ProtocolUtils::compareSpotsForAllocation);

        List<String> ordered = spots.stream().map(v -> v.getFloor() + ":" + v.getSpotName()).toList();
        assertEquals(
            Arrays.asList(
                "1:A",
                "1:A1",
                "1:A2",
                "1:A10",
                "1:AAA1",
                "1:AAA2",
                "1:AAB1",
                "1:B1",
                "2:A1"
            ),
            ordered
        );
    }

    @Test
    public void testLicensePlateValidation() {
        assertTrue(ProtocolUtils.isValidLicensePlate("ABC1D23"));
        assertTrue(ProtocolUtils.isValidLicensePlate("AAA1234"));
        assertTrue(ProtocolUtils.isValidLicensePlate("1234567"));

        assertFalse(ProtocolUtils.isValidLicensePlate(null));
        assertFalse(ProtocolUtils.isValidLicensePlate(""));
        assertFalse(ProtocolUtils.isValidLicensePlate("ABC123"));
        assertFalse(ProtocolUtils.isValidLicensePlate("ABC12345"));
        assertFalse(ProtocolUtils.isValidLicensePlate("ABC-123"));
        assertFalse(ProtocolUtils.isValidLicensePlate("ABC 123"));
    }

    @Test
    public void testStrictIntParsing() {
        JsonObject obj = JsonParser.parseString(
            "{\"valid\": 10, \"zero\": 0, \"neg\": -5, \"floatVal\": 10.5, \"strVal\": \"10\", \"boolVal\": true, \"nullVal\": null}"
        ).getAsJsonObject();

        assertEquals(Integer.valueOf(10), ProtocolUtils.getStrictInt(obj, "valid"));
        assertEquals(Integer.valueOf(0), ProtocolUtils.getStrictInt(obj, "zero"));
        assertEquals(Integer.valueOf(-5), ProtocolUtils.getStrictInt(obj, "neg"));
        assertNull(ProtocolUtils.getStrictInt(obj, "floatVal"));
        assertNull(ProtocolUtils.getStrictInt(obj, "strVal"));
        assertNull(ProtocolUtils.getStrictInt(obj, "boolVal"));
        assertNull(ProtocolUtils.getStrictInt(obj, "nullVal"));
        assertNull(ProtocolUtils.getStrictInt(obj, "missing"));
    }

    @Test
    public void testLogSanitizationMasksSecrets() {
        JsonObject req = JsonParser.parseString(
            "{\"method\":\"login\",\"data\":{\"username\":\"maria\",\"password\":\"Secret123!\",\"token\":\"3c864781-a940-4cf7-82e6-8b7c0c7a7f22\"}}"
        ).getAsJsonObject();

        String sanitized = ProtocolUtils.sanitizeJsonForLog(req);
        assertFalse(sanitized.contains("Secret123!"));
        assertFalse(sanitized.contains("8b7c0c7a7f22"));
        assertTrue(sanitized.contains("\"password\":\"***\""));
        assertTrue(sanitized.contains("\"token\":\"3c864781...\""));
        assertTrue(sanitized.contains("\"username\":\"maria\""));
    }

    @Test
    public void testSessionLogoutRemovesOnlySpecificToken() {
        Session.setSessionUsers(new ArrayList<>());

        SessionUser s1 = new SessionUser();
        s1.setUsername("maria");
        s1.setToken("token-11111111");
        s1.setIpAddress("127.0.0.1");

        SessionUser s2 = new SessionUser();
        s2.setUsername("maria");
        s2.setToken("token-22222222");
        s2.setIpAddress("127.0.0.2");

        Session.insertSessionUser(s1);
        Session.insertSessionUser(s2);

        assertTrue(Session.logout("token-11111111"));
        assertNull(Session.findByToken("token-11111111"));
        assertEquals("maria", Session.findByToken("token-22222222"));

        Session.setSessionUsers(new ArrayList<>());
    }

    private Vaga vaga(String name, int floor) {
        Vaga v = new Vaga();
        v.setSpotName(name);
        v.setFloor(floor);
        v.setType("combustao");
        v.setStatus("disponivel");
        return v;
    }
}
