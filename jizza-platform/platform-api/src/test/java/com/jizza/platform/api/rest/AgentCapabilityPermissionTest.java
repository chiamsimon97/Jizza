package com.jizza.platform.api.rest;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.util.RequiresPermission;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** JZ-52: giving or taking an agent's capability needs AGENT_MODIFY, like the agent's other changes. */
class AgentCapabilityPermissionTest {

  @Test
  void grantAndRevokeNeedAgentModify() {
    for (String name : new String[] {"grant", "revoke"}) {
      Method m = Arrays.stream(AgentController.class.getDeclaredMethods())
          .filter(x -> x.getName().equals(name)).findFirst().orElseThrow();
      RequiresPermission p = m.getAnnotation(RequiresPermission.class);
      assertThat(p).as(name).isNotNull();
      assertThat(p.value()).isEqualTo(Permissions.AGENT_MODIFY);
    }
  }
}
