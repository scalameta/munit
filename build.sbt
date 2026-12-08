import com.typesafe.tools.mima.core.*

import Extensions._

def junitVersion = "4.13.2"

def gcp = "com.google.cloud" % "google-cloud-storage" % "2.71.0"

inThisBuild {
  List(
    // version is set dynamically by sbt-dynver, but let's adjust it
    version := {
      val curVersion = version.value
      def dynVer(out: sbtdynver.GitDescribeOutput): String = {
        def tagVersion = out.ref.dropPrefix
        if (out.isCleanAfterTag) tagVersion
        else if (System.getenv("CI") == null) s"$tagVersion-next-SNAPSHOT" // modified for local builds
        else if (out.commitSuffix.distance == 0) tagVersion
        else if (sys.props.contains("backport.release")) tagVersion
        else curVersion
      }
      dynverGitDescribeOutput.value.mkVersion(dynVer, curVersion)
    },
    organization := "org.scalameta",
    homepage := Some(uri("https://github.com/scalameta/munit")),
    licenses :=
      List("Apache-2.0" -> uri("http://www.apache.org/licenses/LICENSE-2.0")),
    developers := List(Developer(
      "olafurpg",
      "Ólafur Páll Geirsson",
      "olafurpg@gmail.com",
      uri("https://geirsson.com"),
    )),
    scalaVersion := scala213,
    useSuperShell := false,
    // the bundled google-java-format needs 21; pick one our floor JDK can run
    javafmtFormatterCompatibleJavaVersion := 17,
  )
}

// `++` cannot select a matrix row, so the 2.12 cells are named explicitly;
// plugin pins 2.12 itself, so the old `++` prefix is redundant.
def scalafixTargets = List(munitDiff, munit, tests)
  .flatMap(m => List(m.jvm(scala212), m.js(scala212))) ++ List(plugin, docs)
def scalafixOn(args: String) = onEach(scalafixTargets, s"scalafix $args") +
  onEach(scalafixTargets, s"Test/scalafix $args")
addCommandAlias("scalafixAll", "; scalafixEnable" + scalafixOn(""))
addCommandAlias("scalafixCheckAll", "; scalafixEnable" + scalafixOn("--check"))
addCommandAlias("testJVM", onEach(tests.jvm.get, "testFull"))
addCommandAlias("testJS", onEach(allScalaVersions.map(tests.js(_)), "testFull"))
addCommandAlias(
  "testNative",
  onEach(allScalaVersions.map(tests.native(_)), "testFull"),
)
addCommandAlias("checkDiscoveryNative", onEach(tests.native.get, "run"))
addCommandAlias("checkDiscoveryJS", onEach(tests.js.get, "run"))
addCommandAlias(
  "preparePR",
  "; scalafmtSbt; reload; scalafmt; Test/scalafmt ; javafmt ; scalafixCheckAll",
)
val scala2Versions = List(scala213, scala212)

val scala3Versions = List(scala3)
val allScalaVersions = scala2Versions ++ scala3Versions
val releasedScalaVersions = allScalaVersions.toSet + scala3next

val isScala3Setting = Def
  .setting(isScala3(CrossVersion.partialVersion(scalaVersion.value)))

def isScala3(v: Option[(Long, Long)]): Boolean = v.exists(_._1 == 3)

val unpublished = publish / skip := true

def onOtherPlatform(except: AutoPlugin*): Project => Project =
  _.disablePlugins(MimaPlugin +: except *)
val onJS: Project => Project = onOtherPlatform()
val onNative: Project => Project = onOtherPlatform(ScalafixPlugin)

val mimaEnable = Def.settings(
  mimaBinaryIssueFilters +=
    { (x: Problem) => x.matchName.exists(!_.startsWith("munit.internal.")) },
  // the last tag, so the baseline cannot go stale; CI has to fetch tags for it
  mimaPreviousArtifacts := previousStableVersion.value.map(v =>
    if (crossPaths.value) "org.scalameta" %% moduleName.value % v
    else "org.scalameta" % moduleName.value % v
  ).toSet,
)

// The matrix supplies the Scala versions, so crossScalaVersions is gone; what
// is left per platform is mima and the IntelliJ/scalafix opt-outs.
// The discovery guards also check the *next* Scala on JS and Native, which
// needs a row of its own. Its binary version is 3, like scala3, so it would
// collide on both cell id and artifact name: give it an explicit axis, and
// never publish it.
def nextRow = List(VirtualAxis.scalaPartialVersion(scala3next))

val sharedSettings = List(
  javacOptions ++= {
    CrossVersion.partialVersion(scalaVersion.value) match {
      case Some((3, minor)) if minor >= 8 => Seq("--release", "17")
      case _ => Seq("--release", "8")
    }
  },
  scalacOptions ++= {
    CrossVersion.partialVersion(scalaVersion.value) match {
      case Some((2, _)) => List(
          "-Yrangepos",
          "-release:8",
          // -Xlint is unusable because of
          // https://github.com/scala/bug/issues/10448
          "-Ywarn-unused:imports",
          // accept the Scala 3 syntax that the formatter writes
          "-Xsource:3",
        )
      case Some((3, minor)) => List(
          "-language:implicitConversions",
          "-release:" + (if (minor >= 8) "17" else "8"),
        )
      case _ => Nil
    }
  },
  Test / scalacOptions ++= {
    CrossVersion.partialVersion(scalaVersion.value) match {
      case Some((3, minor)) => List("-pagewidth", "80")
      case _ => Nil
    }
  },
  fatalWarnings(Compile),
  fatalWarnings(Test),
)

/* A compiler we do not release on only warns, and so do the snippets that mdoc
 * compiles with Compile / scalacOptions. */
def fatalWarnings(config: Configuration) =
  config / compile / scalacOptions ++= {
    if (!releasedScalaVersions(scalaVersion.value)) Nil
    else CrossVersion.partialVersion(scalaVersion.value) match {
      case Some((2, 12)) => List("-deprecation", "-feature", "-Xfatal-warnings")
      case _ => List("-deprecation", "-feature", "-Werror")
    }
  }

lazy val junit = project.in(file("junit-interface")).settings(
  mimaEnable,
  moduleName := "junit-interface",
  description := "A Java implementation of sbt's test interface for JUnit 4",
  autoScalaLibrary := false,
  crossPaths := false,
  sbtPlugin := false,
  crossScalaVersions := List(allScalaVersions.head),
  libraryDependencies ++= List(
    "junit" % "junit" % junitVersion,
    "org.scala-sbt" % "test-interface" % "1.0",
  ),
  Compile / javacOptions ++= List("--release", "8"),
)

val scalaReflect = Def.setting {
  val ver = if (isScala3Setting.value) scala213 else scalaVersion.value
  "org.scala-lang" % "scala-reflect" % ver % Provided
}

val munitSettings = Def.settings(
  sharedSettings,
  libraryDependencies ++= List(
    scalaReflect.value,
    ("org.portable-scala" %% "portable-scala-reflect" % "1.1.3")
      .cross(CrossVersion.for3Use2_13),
  ),
)

val munitOnJVM: Project => Project = _.dependsOn(junit).settings(
  mimaEnable,
  libraryDependencies ++= List("junit" % "junit" % junitVersion),
)

val munitOnNative: Project => Project = onNative.settings(
  libraryDependencies ++=
    List("org.scala-native" %% "test-interface-sbt-defs" % nativeVersion)
)

val munitOnJS: Project => Project = onJS.settings(libraryDependencies ++= {
  // Published with a plain binary suffix only
  val binary = if (isScala3Setting.value) "2.13" else scalaBinaryVersion.value
  def dep(name: String) = "org.scala-js" % s"${name}_$binary" % scalaJSVersion
  List(dep("scalajs-test-interface"), dep("scalajs-junit-test-runtime"))
})

lazy val munit = projectMatrix.in(file("munit")).dependsOn(munitDiff)
  .settings(munitSettings).crossJvm(allScalaVersions)(munitOnJVM)
  .crossJs(allScalaVersions)(munitOnJS)
  .crossJs(nextRow)(munitOnJS.settings(unpublished))
  .crossNative(allScalaVersions)(munitOnNative)
  .crossNative(nextRow)(munitOnNative.settings(unpublished))

lazy val munitJVM = munit.jvm(scala213)

lazy val plugin = project.in(file("munit-sbt")).enablePlugins(BuildInfoPlugin)
  .settings(
    sharedSettings,
    moduleName := "sbt-munit",
    sbtPlugin := true,
    scalaVersion := scala212,
    // the floor a user of this plugin must be on, not the sbt we build with
    pluginCrossBuild / sbtVersion := {
      scalaBinaryVersion.value match {
        case "2.12" => "1.9.0"
        case _ => "2.0.0"
      }
    },
    buildInfoPackage := "munit.sbtmunit",
    buildInfoKeys := Seq[BuildInfoKey]("munitVersion" -> version.value),
    crossScalaVersions := List(scala212, scala3next),
    libraryDependencies ++= List(gcp),
  ).disablePlugins(MimaPlugin)

val munitDiffSettings = Def.settings(
  moduleName := "munit-diff",
  sharedSettings,
  libraryDependencies ++= List(scalaReflect.value),
)

lazy val munitDiff = projectMatrix.in(file("munit-diff"))
  .settings(munitDiffSettings).crossJvm(allScalaVersions, ss = mimaEnable)()
  .crossJs(allScalaVersions)(onJS).crossJs(nextRow)(onJS.settings(unpublished))
  .crossNative(allScalaVersions)(onNative)
  .crossNative(nextRow)(onNative.settings(unpublished))

val testsSettings = Def.settings(
  sharedSettings,
  buildInfoPackage := "munit",
  buildInfoKeys := Seq[BuildInfoKey](
    "sourceDirectory" -> src("tests", "shared", "main").value.getAbsolutePath,
    scalaVersion,
  ),
  unpublished,
)

val testsJVMSettings = Def.settings(
  Test / fork := true,
  Test / parallelExecution := true,
  Test / testOptions += Tests.Argument(TestFrameworks.MUnit, "+b"),
)

val testsOnJS: Project => Project = onJS.settings(
  Compile / mainClass := Some("munit.ReflectiveInstantiationCheck"),
  scalaJSUseMainModuleInitializer := true,
  jsEnv := Def.uncached {
    val log = sLog.value
    if (System.getenv("MUNIT_JS_ENV") == "jsdom") {
      log.info("Testing in JSDOMNodeJSEnv")
      new org.scalajs.jsenv.jsdomnodejs.JSDOMNodeJSEnv
    } else {
      log.info("Testing in NodeJSEnv")
      new org.scalajs.jsenv.nodejs.NodeJSEnv
    }
  },
)

lazy val tests = projectMatrix.in(file("tests")).dependsOn(munit)
  .enablePlugins(BuildInfoPlugin).settings(testsSettings)
  .crossNative(allScalaVersions)(onNative).crossNative(nextRow)(onNative)
  .crossJs(allScalaVersions)(testsOnJS).crossJs(nextRow)(testsOnJS)
  .crossJvm(allScalaVersions, ss = testsJVMSettings)().disablePlugins(MimaPlugin)

// A matrix cell per Scala version replaces `+`, so the platform-wide commands
// are aliases over the cells rather than one cross-built project.
def onEach(ps: Seq[Project], task: String) = ps.map(p => s"${p.id}/$task")
  .mkString("; ", "; ", "")

lazy val docs = project.in(file("munit-docs")).dependsOn(munitJVM)
  .enablePlugins(MdocPlugin, DocusaurusPlugin).disablePlugins(MimaPlugin)
  .settings(
    sharedSettings,
    unpublished,
    moduleName := "munit-docs",
    libraryDependencies += "org.scalameta" %% "munit-scalacheck" % "1.3.0",
    crossScalaVersions := List(scala213, scala212),
    Test / skip := true,
    mdocOut := (ThisBuild / baseDirectory).value / "website" / "target" / "docs",
    mdocExtraArguments := List("--no-link-hygiene"),
    mdocVariables := Map(
      "VERSION" -> version.value.replaceFirst("\\+.*", ""),
      "STABLE_VERSION" -> "1.0.4",
    ),
    fork := false,
  )

// Aggregate only: it builds nothing, so it has no artifact to publish and
// nothing to check for binary compatibility.
lazy val root = rootProject.withId("munit-root").autoAggregate.settings(
  unpublished,
  mimaPreviousArtifacts := Set.empty,
  crossScalaVersions := List(),
)

Global / excludeLintKeys ++= Set(mimaPreviousArtifacts)

def src(name: String, dir: String, cfg: String) = Def
  .setting[File]((ThisBuild / baseDirectory).value / name / dir / "src" / cfg)
