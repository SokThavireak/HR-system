package com.hrms.service;

import com.hrms.entity.ActivityLog;
import com.hrms.repository.ActivityLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ActivityLogService {

    private final SiteAccess access;
    private final ActivityLogRepository activityLogRepository;

    public void log(String message, String type) {
        ActivityLog log = new ActivityLog(message, type, LocalDateTime.now());
        log.setWorksiteId(access.logSiteId());
        activityLogRepository.save(log);
    }

    public List<ActivityLog> getRecentLogs() {
        return activityLogRepository.findTop10ByWorksiteIdOrderByTimestampDesc(access.hrSite().getId());
    }

    public Page<ActivityLog> getAllLogs(Pageable pageable) {
        return activityLogRepository.findByWorksiteIdOrderByTimestampDesc(access.hrSite().getId(), pageable);
    }
}
