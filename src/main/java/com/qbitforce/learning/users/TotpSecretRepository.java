package com.qbitforce.learning.users;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TotpSecretRepository extends JpaRepository<TotpSecret, Long> {}
