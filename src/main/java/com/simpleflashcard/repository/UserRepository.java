package com.simpleflashcard.repository;

import com.simpleflashcard.model.User;

import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface UserRepository extends MongoRepository<User, String> {

    Optional<User> findByGoogleSub(String googleSub);

    Optional<User> findByHandle(String handle);
}
