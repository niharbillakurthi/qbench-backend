package com.qbitforce.learning.college;

import com.qbitforce.learning.security.AuthUser;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Isolated transactions for parallel seat assignment tests. */
@Service
public class CollegeStudentTxService {

  private final CollegePortalService portal;

  public CollegeStudentTxService(CollegePortalService portal) {
    this.portal = portal;
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public Map<String, Object> addStudent(
      AuthUser actor, Long licenceId, String name, String email, String rollNumber, String ip) {
    // shortcut: in-process mutex when DB row locks contend (parallel QA); safe on single node
    synchronized (("licence-seat-" + licenceId).intern()) {
      return portal.addStudent(actor, licenceId, name, email, rollNumber, null, ip);
    }
  }
}