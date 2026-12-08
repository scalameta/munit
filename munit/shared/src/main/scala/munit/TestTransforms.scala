package munit

import scala.concurrent.Future
import scala.util.control.NonFatal
import scala.util.{Failure, Success}

trait TestTransforms {
  this: BaseFunSuite =>

  final class TestTransform(val name: String, fn: Test => Test)
      extends Function1[Test, Test] {
    def apply(v1: Test): Test = fn(v1)
  }

  def munitTestTransforms: List[TestTransform] =
    List(munitFailTransform, munitFlakyTransform)

  final def munitTestTransform(test: Test): Test =
    try munitTestTransforms.foldLeft(test) { case (t, fn) => fn(t) }
    catch { case NonFatal(e) => test.withBody(() => Future.failed(e)) }

  final def munitFailTransform: TestTransform = new TestTransform(
    "fail",
    { t =>
      if (t.tags(Fail)) t.withBodyMap(
        _.transform(res =>
          if (res.isSuccess) Failure(
            throw new FailException(
              munitLines
                .formatLine(t.location, "expected failure but test passed"),
              t.location,
            )
          )
          else Success(())
        )(using
          munitExecutionContext
        )
      )
      else t
    },
  )

  def munitFlakyOK: Boolean = "true" == System.getenv("MUNIT_FLAKY_OK")
  final def munitFlakyTransform: TestTransform = new TestTransform(
    "flaky",
    { t =>
      if (t.tags(Flaky) && munitFlakyOK) t
        .withBodyMap(_.recover { case ex => new TestValues.FlakyFailure(ex) }(
          using munitExecutionContext
        ))
      else t
    },
  )

  /**
   * Optionally augment a failure with additional information.
   *
   * Failures that are not `FailExceptionLike` subclasses will be wrapped, if needed.
   */
  def munitAppendToFailureMessage(
      buildSuffix: Test => Option[String]
  ): TestTransform = new TestTransform(
    "failureSuffix",
    { t =>
      t.withBodyMap {
        _.transform { f =>
          f.recoverWith { case exception =>
            buildSuffix(t).fold(f) { suffix =>
              def append(existing: String): String =
                if (existing.endsWith("\n")) s"$existing$suffix\n"
                else s"$existing\n$suffix"

              Failure(Exceptions.rootCause(exception) match {
                case fel: FailExceptionLike[?] => fel.updateMessage(append)
                case e => new FailException(
                    message =
                      append(Option(e.getMessage).getOrElse(e.getClass.getName)),
                    cause = e,
                    isStackTracesEnabled = false,
                    location = t.location,
                  )
              })
            }
          }
        }(using munitExecutionContext)
      }
    },
  )
}
