package com.simpleflashcard.repository;


import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import com.mongodb.client.model.Filters;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.session.MapSession;

import com.simpleflashcard.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class MongoSessionRepositoryTest {

    @Autowired
    MongoSessionRepository sessions;
    @Autowired
    MongoTemplate mongo;

    @BeforeEach
    void clean() {
        mongo.getCollection(MongoSessionRepository.COLLECTION).deleteMany(new Document());
    }

    @Test
    void savesAndLoadsAttributesWithoutStoringTheRawId() {
        MapSession s = sessions.createSession();
        s.setAttribute("greeting", "hello");
        sessions.save(s);

        assertThat(sessions.findById(s.getId()).<String>getAttribute("greeting")).isEqualTo("hello");
        Document stored = mongo.getCollection(MongoSessionRepository.COLLECTION).find().first();
        assertThat(stored.getString("_id")).isEqualTo(MongoSessionRepository.key(s.getId())).isNotEqualTo(s.getId());
        assertThat(stored.getDate("expireAt")).isAfter(java.util.Date.from(Instant.now().plus(Duration.ofDays(29))));
    }

    @Test
    void changingTheIdRemovesTheOldRecord() {
        MapSession s = sessions.createSession();
        sessions.save(s);
        String oldId = s.getId();

        MapSession loaded = sessions.findById(oldId);
        loaded.changeSessionId();
        sessions.save(loaded);

        assertThat(sessions.findById(oldId)).isNull();
        assertThat(sessions.findById(loaded.getId())).isNotNull();
        assertThat(mongo.getCollection(MongoSessionRepository.COLLECTION).countDocuments()).isEqualTo(1);
    }

    @Test
    void expiredAndUnreadableSessionsAreDiscarded() {
        MapSession s = sessions.createSession();
        s.setMaxInactiveInterval(Duration.ofSeconds(1));
        s.setLastAccessedTime(Instant.now().minusSeconds(10));
        sessions.save(s);
        assertThat(sessions.findById(s.getId())).isNull();

        MapSession broken = sessions.createSession();
        sessions.save(broken);
        mongo.getCollection(MongoSessionRepository.COLLECTION).updateOne(
                Filters.eq("_id", MongoSessionRepository.key(broken.getId())),
                new Document("$set", new Document("attributes", new org.bson.types.Binary(new byte[] {1, 2, 3}))));
        assertThat(sessions.findById(broken.getId())).isNull();
        assertThat(mongo.getCollection(MongoSessionRepository.COLLECTION).countDocuments()).isZero();
    }
}
