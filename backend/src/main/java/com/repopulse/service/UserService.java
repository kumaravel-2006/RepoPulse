package com.repopulse.service;

import com.repopulse.entity.User;
import com.repopulse.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;

@Service
public class UserService {

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public User saveOrGetUser(Map<String, Object> githubUser) {
        return saveOrGetUser(githubUser, null);
    }

    public User saveOrGetUser(Map<String, Object> githubUser, String accessToken) {

        Long githubId = ((Number) githubUser.get("id")).longValue();
        String username = (String) githubUser.get("login");

        User user = userRepository.findByGithubId(githubId)
                .orElseGet(() -> {
                    User newUser = new User();
                    newUser.setGithubId(githubId);
                    newUser.setUsername(username);
                    newUser.setCreatedAt(Instant.now());
                    return newUser;
                });

        user.setUsername(username);
        if (accessToken != null && !accessToken.isBlank()) {
            user.setGithubAccessToken(accessToken);
        }

        return userRepository.save(user);
    }
}