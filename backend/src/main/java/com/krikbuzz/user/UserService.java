package com.krikbuzz.user;

import com.krikbuzz.common.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    public UserResponse get(long id) {
        return users.findById(id).map(UserResponse::from).orElseThrow(() -> new ResourceNotFoundException("User", id));
    }

    @Transactional
    public UserResponse updateDisplayName(long id, String displayName) {
        User u = users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User", id));
        u.setDisplayName(displayName.trim());
        return UserResponse.from(u);
    }

    public Page<UserResponse> list(Pageable pageable) {
        return users.findAll(pageable).map(UserResponse::from);
    }
}
