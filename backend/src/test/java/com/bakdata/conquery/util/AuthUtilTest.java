package com.bakdata.conquery.util;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;
import java.util.stream.Stream;

import com.bakdata.conquery.io.storage.MetaStorage;
import com.bakdata.conquery.models.auth.entities.User;
import com.bakdata.conquery.models.identifiable.ids.specific.DatasetId;
import com.bakdata.conquery.models.identifiable.ids.specific.ManagedExecutionId;
import com.bakdata.conquery.models.worker.DatasetRegistry;
import org.junit.jupiter.api.Test;

class AuthUtilTest {

	@Test
	void removesServiceUserWhenListedExecutionIsMissing() {
		final MetaStorage storage = mock(MetaStorage.class);
		final User serviceUser = new User("service-user", "Service user", storage);
		final ManagedExecutionId missingExecution = new ManagedExecutionId(new DatasetId("dataset"), UUID.randomUUID());
		missingExecution.setDomain(storage);
		when(storage.getAllExecutionIds()).thenReturn(Stream.of(missingExecution));

		AuthUtil.cleanUpUserAndBelongings(serviceUser, storage, mock(DatasetRegistry.class));

		verify(storage).removeUser(serviceUser.getId());
	}
}
