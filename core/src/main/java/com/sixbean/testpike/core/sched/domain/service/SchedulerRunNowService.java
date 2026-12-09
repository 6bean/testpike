package com.sixbean.testpike.core.sched.domain.service;

import java.util.Set;


public interface SchedulerRunNowService {

    
    com.sixbean.testpike.core.sched.api.dto.SchedulerRunNowInfo run(String jobName, Long operatorId);

    
    Set<String> jobNames();
}
