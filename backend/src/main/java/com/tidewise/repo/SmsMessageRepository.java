package com.tidewise.repo;

import com.tidewise.domain.SmsMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SmsMessageRepository extends JpaRepository<SmsMessage, Long> {
    List<SmsMessage> findTop50ByOrderByIdDesc();
    List<SmsMessage> findTop20ByToOrderByIdDesc(String to);
}
