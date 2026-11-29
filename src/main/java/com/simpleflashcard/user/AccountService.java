package com.simpleflashcard.user;

import org.springframework.stereotype.Service;

import com.simpleflashcard.common.ApiException;
import com.simpleflashcard.deck.DeckService;
import com.simpleflashcard.session.MongoSessionRepository;
import com.simpleflashcard.study.StudyService;

/** Account-wide actions that touch several collections. */
@Service
public class AccountService {

    private final UserRepository users;
    private final DeckService decks;
    private final StudyService study;
    private final MongoSessionRepository sessions;

    public AccountService(UserRepository users, DeckService decks, StudyService study, MongoSessionRepository sessions) {
        this.users = users;
        this.decks = decks;
        this.study = study;
        this.sessions = sessions;
    }

    /** Ends every sign-in session of this user, on every device. Returns how many were ended. */
    public long signOutEverywhere(User user) {
        return sessions.deleteByPrincipal(user.getGoogleSub());
    }

    /** Deletes the user, their decks (with everyone's progress on them), their study data and their sessions. */
    public void delete(User user, String confirm) {
        if (!Handles.normalize(confirm).equals(user.getHandle())) {
            throw ApiException.badRequest("confirm-mismatch", "Type your handle exactly to confirm.");
        }
        decks.deleteAllOwnedBy(user);
        study.deleteAllFor(user);
        users.delete(user);
        signOutEverywhere(user);
    }
}
