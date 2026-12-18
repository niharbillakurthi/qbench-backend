package com.qbitforce.learning.quiz;

import com.qbitforce.learning.config.Time;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ModuleCompletionService {

  private final ModuleCompletionRepository completions;

  public ModuleCompletionService(ModuleCompletionRepository completions) {
    this.completions = completions;
  }

  @Transactional
  public void markComplete(Long userId, Long moduleId) {
    if (completions.existsByUserIdAndModuleId(userId, moduleId)) {
      return;
    }
    ModuleCompletion row = new ModuleCompletion();
    row.setUserId(userId);
    row.setModuleId(moduleId);
    row.setCompletedAt(Time.now());
    completions.save(row);
  }

  @Transactional(readOnly = true)
  public boolean isComplete(Long userId, Long moduleId) {
    return completions.existsByUserIdAndModuleId(userId, moduleId);
  }
}