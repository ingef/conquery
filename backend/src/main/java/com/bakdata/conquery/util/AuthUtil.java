package com.bakdata.conquery.util;

import com.bakdata.conquery.io.storage.MetaStorage;
import com.bakdata.conquery.models.auth.entities.User;
import com.bakdata.conquery.models.execution.ManagedExecution;
import com.bakdata.conquery.models.forms.configs.FormConfig;
import com.bakdata.conquery.models.identifiable.ids.specific.ManagedExecutionId;
import com.bakdata.conquery.models.query.ExecutionManager;
import com.bakdata.conquery.models.worker.DatasetRegistry;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

@UtilityClass
@Slf4j
public class AuthUtil {

	/**
	 * When the execution finishes, the service user and all its executions are cleaned up.
	 */
	public synchronized void cleanUpUserAndBelongings(User user, MetaStorage storage, DatasetRegistry<?> datasetRegistry) {

		log.debug("BEGIN Removing user '{}' and it's assets", user);

		// Remove form configurations
		int countForms = 0;
		for (FormConfig formConfig : storage.getAllFormConfigs().toList()) {
			if (!user.isOwner(formConfig)) {
				continue;
			}
			log.trace("Cleaning form config '{}' for user '{}'", formConfig.getId(), user.getId());
			storage.removeFormConfig(formConfig.getId());
			countForms++;
		}

		// Remove executions
		int countExecs = 0;
		for (ManagedExecutionId exec : storage.getAllExecutionIds().toList()) {
			final ManagedExecution execution = exec.get();
			if (execution == null || !user.isOwner(execution)) {
				continue;
			}
			log.trace("Cleaning execution '{}' for user '{}'", exec, user.getId());
			try{
				ExecutionManager executionManager = datasetRegistry.get(exec.getDataset()).getExecutionManager();
				executionManager.clearQueryResults(exec);

			} catch (Exception e) {
				log.error("Failed to clean query {}", exec, e);
			}
			storage.removeExecution(exec);
			countExecs++;
		}

		log.debug("Removed {} form configs and {} executions for user '{}'", countForms, countExecs, user);

		storage.getAllGroups()
			   .filter(group -> group.containsUser(user.getId()))
			   .forEach(group ->
						{
							group.removeMember(user.getId());
							group.updateStorage();
							log.debug("Removed user '{}' from group '{}'", user.getId(), group.getId());
						}
			   );


		storage.removeUser(user.getId());

		log.debug("FINISHED Removing user '{}' and it's assets", user.getId());
	}
}
