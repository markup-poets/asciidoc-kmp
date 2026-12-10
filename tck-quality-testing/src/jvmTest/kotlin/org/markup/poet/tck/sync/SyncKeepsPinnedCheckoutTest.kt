package org.markup.poet.tck.sync

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A sync must leave an existing checkout at its commit (the pin) unless told to pull. */
class SyncKeepsPinnedCheckoutTest {

    private fun service(git: MockGitOperations, pullExisting: Boolean? = null): DefaultTckSyncService {
        val localPath = Files.createTempDirectory("tck-sync").resolve("repository").toString()
        val validator = MockSyncValidator(structureResult = ValidationResult.Valid(49))
        return if (pullExisting == null) {
            DefaultTckSyncService("https://example.com/repo.git", localPath, gitOperations = git, validator = validator)
        } else {
            DefaultTckSyncService(
                "https://example.com/repo.git", localPath,
                gitOperations = git, validator = validator, pullExisting = pullExisting,
            )
        }
    }

    @Test
    fun existingCheckoutIsNotPulledByDefault() = runBlocking {
        val git = MockGitOperations(isValidRepo = true)
        service(git).sync()
        assertFalse(git.pullCalled)
        assertFalse(git.cloneCalled)
    }

    @Test
    fun existingCheckoutIsPulledWhenAskedTo() = runBlocking {
        val git = MockGitOperations(isValidRepo = true)
        service(git, pullExisting = true).sync()
        assertTrue(git.pullCalled)
    }
}
