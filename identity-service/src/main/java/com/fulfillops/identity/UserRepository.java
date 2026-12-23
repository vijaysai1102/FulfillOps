package com.fulfillops.identity;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, UUID> {

    @Query("SELECT u FROM User u WHERE lower(u.email) = lower(:email)")
    Optional<User> findByEmail(String email);

    @Query("SELECT u FROM User u WHERE lower(u.email) LIKE lower(concat('%', :search, '%')) "
            + "OR lower(u.fullName) LIKE lower(concat('%', :search, '%'))")
    Page<User> search(String search, Pageable pageable);
}
