package com.tolaram.mtms.api;

/**
 * An authenticated API session. Immutable, so it can be shared safely between threads.
 *
 * @param username  the account the session belongs to
 * @param authToken the access token; never log it
 */
public record ApiSession(String username, String authToken) {

    @Override
    public String toString() {
        return "ApiSession[username=" + username + ", authToken=****]";
    }
}
