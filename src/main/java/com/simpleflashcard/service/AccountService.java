package com.simpleflashcard.service;

import com.simpleflashcard.model.User;
import com.simpleflashcard.repository.UserRepository;
import com.simpleflashcard.util.Handles;

import org.springframework.stereotype.Service;

import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.repository.MongoSessionRepository;

/** Account-wide actions that touch several collections. */
@Service
public class AccountService {

    private final UserRepository users;
    private final DeckService decks;
    private final StudyService study;
    private final MongoSessionRepository sessions;
    private final SocialService social;
    private final ApiTokenService tokens;

    public AccountService(UserRepository users, DeckService decks, StudyService study, MongoSessionRepository sessions,
            SocialService social, ApiTokenService tokens) {
        this.users = users;
        this.decks = decks;
        this.study = study;
        this.sessions = sessions;
        this.social = social;
        this.tokens = tokens;
    }

    /** Ends every sign-in session of this user, on every device. Returns how many were ended. */
    public long signOutEverywhere(User user) {
        return sessions.deleteByPrincipal(user.getGoogleSub());
    }

    /**
     * Deletes the user, their decks (with everyone's progress, likes, bookmarks and reports on them),
     * their own study data, likes, bookmarks, reports and access tokens, and their sessions.
     */
    public void delete(User user, String confirm) {
        if (!Handles.normalize(confirm).equals(user.getHandle())) {
            throw ApiException.badRequest("confirm-mismatch", "Type your handle exactly to confirm.");
        }
        social.deleteAllFor(user);   // first, so like/bookmark counts on other people's decks go back down
        decks.deleteAllOwnedBy(user);
        study.deleteAllFor(user);
        tokens.deleteAllFor(user);
        users.delete(user);
        signOutEverywhere(user);
    }
}
