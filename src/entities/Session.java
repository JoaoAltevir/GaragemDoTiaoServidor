package entities;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class Session {

    public static final String SERVER_ADMIN_TOKEN = "SERVER-INTERNAL-" + UUID.randomUUID().toString();

    private static final List<User> users = new ArrayList<>();
    private static final List<SessionUser> sessionUsers = new ArrayList<>();
    private static final List<Vaga> vagas = new ArrayList<>();
    private static final List<Vehicle> vehicles = new ArrayList<>();
    private static final List<Ticket> tickets = new ArrayList<>();

    public static synchronized List<User> getUsers() {
        return new ArrayList<>(users);
    }

    public static synchronized void setUsers(List<User> userList) {
        users.clear();
        if (userList != null) {
            users.addAll(userList);
        }
    }

    public static synchronized void insertUser(User user) {
        removeUser(user.getUsername());
        Session.users.add(user);
    }

    public static synchronized void removeUser(String username) {
        users.removeIf(user -> user.getUsername().equals(username));
    }

    public static synchronized void updateUserName(String username, String name) {
        for (User user : users) {
            if (user.getUsername().equals(username)) {
                user.setName(name);
            }
        }
    }

    public static synchronized User findUserByUsername(String username) {
        for (User user : users) {
            if (user.getUsername().equals(username)) {
                return user;
            }
        }
        return null;
    }

    public static synchronized List<SessionUser> getSessionUsers() {
        return new ArrayList<>(sessionUsers);
    }

    public static synchronized void setSessionUsers(List<SessionUser> sessionList) {
        sessionUsers.clear();
        if (sessionList != null) {
            sessionUsers.addAll(sessionList);
        }
    }

    public static synchronized void insertSessionUser(SessionUser sessionUser) {
        sessionUsers.removeIf(s -> s.getToken().equals(sessionUser.getToken()));
        Session.sessionUsers.add(sessionUser);
    }

    public static synchronized void removeSessionUser(String username) {
        sessionUsers.removeIf(sessionUser -> sessionUser.getUsername().equals(username));
    }

    public static synchronized List<Vaga> getVagas() {
        return new ArrayList<>(vagas);
    }

    public static synchronized void setVagas(List<Vaga> vagaList) {
        vagas.clear();
        if (vagaList != null) {
            vagas.addAll(vagaList);
        }
    }

    public static synchronized List<Vehicle> getVehicles() {
        return new ArrayList<>(vehicles);
    }

    public static synchronized void setVehicles(List<Vehicle> vehicleList) {
        vehicles.clear();
        if (vehicleList != null) {
            vehicles.addAll(vehicleList);
        }
    }

    public static synchronized List<Ticket> getTickets() {
        return new ArrayList<>(tickets);
    }

    public static synchronized void setTickets(List<Ticket> ticketList) {
        tickets.clear();
        if (ticketList != null) {
            tickets.addAll(ticketList);
        }
    }

    public static synchronized boolean logout(String token) {
        return sessionUsers.removeIf(sessionUser -> sessionUser.getToken().equals(token));
    }

    public static synchronized boolean deleteUser(String username) {
        boolean existed = users.removeIf(user -> user.getUsername().equals(username));
        removeSessionUser(username);
        return existed;
    }

    public static synchronized String findByToken(String token) {
        for (SessionUser sessionUser : sessionUsers) {
            if (sessionUser.getToken().equals(token)) {
                return sessionUser.getUsername();
            }
        }
        return null;
    }

    public static synchronized SessionUser findSessionByToken(String token) {
        for (SessionUser sessionUser : sessionUsers) {
            if (sessionUser.getToken().equals(token)) {
                return sessionUser;
            }
        }
        return null;
    }

}
