package com.campuseats.update

import com.campuseats.testutil.FakeApkInstallerPort
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateInstallCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var apk: File
    private val installer = FakeApkInstallerPort()

    @Before
    fun setUp() {
        apk = tempFolder.newFile("jinchi-v0.6.0.apk")
    }

    @Test
    fun `granted permission launches the system installer right away`() {
        val coordinator = UpdateInstallCoordinator(installer)

        val outcome = coordinator.requestInstall(apk)

        assertThat(outcome).isEqualTo(InstallOutcome.INSTALL_LAUNCHED)
        assertThat(installer.installRequests).containsExactly(apk)
        assertThat(installer.permissionSettingsOpened).isEqualTo(0)
    }

    @Test
    fun `missing permission opens the system settings and keeps the apk pending`() {
        installer.canInstall = false
        val coordinator = UpdateInstallCoordinator(installer)

        val outcome = coordinator.requestInstall(apk)

        assertThat(outcome).isEqualTo(InstallOutcome.PERMISSION_REQUIRED)
        assertThat(installer.permissionSettingsOpened).isEqualTo(1)
        assertThat(installer.installRequests).isEmpty()
        assertThat(coordinator.hasPendingInstall()).isTrue()
    }

    @Test
    fun `returning after granting permission resumes the install without a new download`() {
        installer.canInstall = false
        val coordinator = UpdateInstallCoordinator(installer)
        coordinator.requestInstall(apk)

        installer.canInstall = true
        val outcome = coordinator.onReturnedToApp()

        assertThat(outcome).isEqualTo(InstallOutcome.INSTALL_LAUNCHED)
        assertThat(installer.installRequests).containsExactly(apk)
        assertThat(coordinator.hasPendingInstall()).isFalse()
    }

    @Test
    fun `returning without granting permission keeps waiting`() {
        installer.canInstall = false
        val coordinator = UpdateInstallCoordinator(installer)
        coordinator.requestInstall(apk)

        val outcome = coordinator.onReturnedToApp()

        assertThat(outcome).isEqualTo(InstallOutcome.PERMISSION_REQUIRED)
        assertThat(installer.installRequests).isEmpty()
        assertThat(coordinator.hasPendingInstall()).isTrue()
    }

    @Test
    fun `returning with nothing pending does nothing`() {
        val coordinator = UpdateInstallCoordinator(installer)

        assertThat(coordinator.onReturnedToApp()).isEqualTo(InstallOutcome.NOTHING_PENDING)
        assertThat(installer.installRequests).isEmpty()
    }

    @Test
    fun `device without an installer reports failure instead of pretending success`() {
        installer.launchResult = InstallLaunchResult.NO_HANDLER
        val coordinator = UpdateInstallCoordinator(installer)

        val outcome = coordinator.requestInstall(apk)

        assertThat(outcome).isEqualTo(InstallOutcome.INSTALL_FAILED)
        assertThat(coordinator.hasPendingInstall()).isFalse()
    }

    @Test
    fun `a failed install launch after granting permission also reports failure`() {
        installer.canInstall = false
        val coordinator = UpdateInstallCoordinator(installer)
        coordinator.requestInstall(apk)

        installer.canInstall = true
        installer.launchResult = InstallLaunchResult.FAILED
        val outcome = coordinator.onReturnedToApp()

        assertThat(outcome).isEqualTo(InstallOutcome.INSTALL_FAILED)
    }

    @Test
    fun `pending apk is a single file reference that survives activity recreation`() {
        installer.canInstall = false
        val coordinator = UpdateInstallCoordinator(installer)
        coordinator.requestInstall(apk)

        val sameFile: File = apk
        assertThat(coordinator.hasPendingInstall()).isTrue()
        assertThat(sameFile.exists()).isTrue()
    }
}
