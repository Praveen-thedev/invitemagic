package com.invitemagic;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
@org.springframework.test.context.ContextConfiguration(initializers = AuthTestInitializer.class)
class InvitemagicApplicationTests {

	@Test
	void contextLoads() {
	}

}
