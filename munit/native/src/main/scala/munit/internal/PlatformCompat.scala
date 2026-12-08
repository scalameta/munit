package munit.internal

import munit.MUnitRunner

import sbt.testing.{EventHandler, Logger, Task, TaskDef}

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{
  Executors, ThreadFactory, TimeUnit, TimeoutException,
}

import scala.concurrent.duration.{Duration, FiniteDuration}
import scala.concurrent.{Await, Awaitable, ExecutionContext, Future, Promise}
import scala.scalanative.meta.LinktimeInfo.isMultithreadingEnabled
import scala.scalanative.reflect.Reflect
import scala.util.control.NonFatal

// Delay reachability of multithreading capability
// Would not force multithreading support unless explicitly configured by the user
// or if using threads in the tests
private object LazyMultithreadingSupport {
  val sh = Executors.newSingleThreadScheduledExecutor(new ThreadFactory {
    val counter = new AtomicInteger
    def threadNumber() = counter.incrementAndGet()
    def newThread(r: Runnable) =
      new Thread(r, s"munit-scheduler-${threadNumber()}") {
        setDaemon(true)
        setPriority(Thread.NORM_PRIORITY)
      }
  })
}
object PlatformCompat {
  import LazyMultithreadingSupport.*

  val executionContext: ExecutionContext = ExecutionContext.global

  def awaitResult[T](awaitable: Awaitable[T]): T = {
    if (!isMultithreadingEnabled) Thread.`yield`() // invokes SN 0.4 scalanative.runtime.loop()
    Await.result(awaitable, Duration.Inf)
  }

  def sleep(duration: FiniteDuration): Unit = Thread.sleep(duration.toMillis)

  def executeAsync(
      task: Task,
      eventHandler: EventHandler,
      loggers: Array[Logger],
  ): Future[Unit] = {
    task.execute(eventHandler, loggers)
    Future.successful(())
  }

  def waitAtMost[T](
      startFuture: () => Future[T],
      duration: Duration,
      ec: ExecutionContext,
  ): Future[T] =
    if (!isMultithreadingEnabled) startFuture()
    else if (!duration.isFinite) startFuture()
    else {
      val onComplete = Promise[T]()
      val timeout = sh.schedule[Unit](
        () =>
          onComplete
            .tryFailure(new TimeoutException(s"test timed out after $duration")),
        duration.toMillis,
        TimeUnit.MILLISECONDS,
      )
      def completeWith(result: util.Try[T]): Unit = {
        onComplete.tryComplete(result)
        timeout.cancel(false)
      }
      ec.execute(() =>
        try startFuture().onComplete(completeWith)(using ec)
        catch { case NonFatal(ex) => completeWith(util.Failure(ex)) }
      )
      onComplete.future
    }

  def setTimeout(ms: Int)(body: => Unit): () => Unit =
    if (!isMultithreadingEnabled) {
      // Thread.sleep(ms)
      body
      () => ()
    } else {
      val scheduled = sh.schedule[Unit](() => body, ms, TimeUnit.MILLISECONDS)

      () => scheduled.cancel(false)
    }

  // Scala Native does not support looking up annotations at runtime.
  def isIgnoreSuite(cls: Class[?]): Boolean = false

  final val isJVM = false
  final val isJS = false
  final val isNative = true

  def newRunner(
      taskDef: TaskDef,
      classLoader: ClassLoader,
  ): Option[MUnitRunner] = Reflect
    .lookupInstantiatableClass(taskDef.fullyQualifiedName()).map(cls =>
      new MUnitRunner(
        cls.runtimeClass.asInstanceOf[Class[? <: munit.Suite]],
        cls.newInstance().asInstanceOf[munit.Suite],
      )
    )
  private var myClassLoader: ClassLoader = null
  def setThisClassLoader(loader: ClassLoader): Unit = myClassLoader = loader
  def getThisClassLoader: ClassLoader = myClassLoader

  type InvocationTargetException = java.lang.reflect.InvocationTargetException
  type UndeclaredThrowableException =
    java.lang.reflect.UndeclaredThrowableException

  class LogBuffer {
    private val buffer = new java.util.concurrent.ConcurrentLinkedDeque[String]
    def append(message: String): Unit =
      if (message ne null) buffer.addLast(message)
    def flush(): String = {
      val sb = new java.lang.StringBuilder()
      while ({
        val line = buffer.pollFirst()
        val ok = line ne null
        if (ok) {
          if (sb.length() != 0) sb.append('\n')
          sb.append(line)
        }
        ok
      }) {}
      sb.toString
    }
  }

}
