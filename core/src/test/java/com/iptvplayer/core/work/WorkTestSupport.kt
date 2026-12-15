package com.iptvplayer.core.work

import android.content.Context
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.ForegroundUpdater
import androidx.work.ProgressUpdater
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import java.util.UUID
import java.util.concurrent.Executor

internal fun testWorkerParameters(
    input: Data = Data.EMPTY,
    runAttemptCount: Int = 0,
): WorkerParameters {
    val executor = Executor { it.run() }
    val taskExecutor = WorkManagerTaskExecutor(executor)
    return WorkerParameters(
        UUID.randomUUID(),
        input,
        emptySet(),
        WorkerParameters.RuntimeExtras(),
        runAttemptCount,
        0,
        executor,
        Dispatchers.Unconfined,
        taskExecutor,
        object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ) = throw UnsupportedOperationException()
        },
        object : ProgressUpdater {
            override fun updateProgress(context: Context, id: UUID, data: Data): ListenableFuture<Void> =
                throw UnsupportedOperationException()
        },
        object : ForegroundUpdater {
            override fun setForegroundAsync(
                context: Context,
                id: UUID,
                foregroundInfo: ForegroundInfo,
            ): ListenableFuture<Void> = throw UnsupportedOperationException()
        },
    )
}
