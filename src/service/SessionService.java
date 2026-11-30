package service;

import java.util.List;

import entities.Session;
import entities.SessionUser;
import entities.Ticket;
import entities.User;
import entities.Vaga;
import entities.Vehicle;

public class SessionService {

    public List<User> getAllUsers() {
        return Session.getUsers();
    }

    public List<SessionUser> getAllSessionUsers() {
        return Session.getSessionUsers();
    }

    public List<Vaga> getAllVagas() {
        return Session.getVagas();
    }

    public List<Vehicle> getAllVehicles() {
        return Session.getVehicles();
    }

    public List<Ticket> getAllTickets() {
        return Session.getTickets();
    }

    public void insertUsers(List<User> users) {
        for (User user : users) {
            Session.insertUser(user);
        }
    }

    public void insertSessionUsers(List<SessionUser> users) {
        for (SessionUser sessionUser : users) {
            Session.insertSessionUser(sessionUser);
        }
    }

    public SessionUser isLogged(String username) {
        List<SessionUser> sessionUsers = Session.getSessionUsers();
        for (SessionUser sessionUser : sessionUsers) {
            if (sessionUser.getUsername().equals(username)) {
                return sessionUser;
            }
        }
        return null;
    }

}
