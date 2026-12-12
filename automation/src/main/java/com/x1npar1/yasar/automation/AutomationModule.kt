package com.x1npar1.yasar.automation

import com.x1npar1.yasar.automation.service.AccessibilityDeviceController
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class AutomationModule {
    @Binds abstract fun device(impl: AccessibilityDeviceController): DeviceController
}
