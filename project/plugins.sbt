addSbtPlugin("com.github.sbt" % "sbt-ci-release" % "1.12.1")

addSbtPlugin("com.github.sbt" % "sbt-matrix-sources" % "0.2.1")

addSbtPlugin("com.eed3si9n" % "sbt-buildinfo" % "0.13.1")

addSbtPlugin("org.scalameta" % "sbt-mdoc" % "2.9.1")

addSbtPlugin("org.scalameta" % "sbt-scalafmt" % "2.6.2")

addSbtPlugin("ch.epfl.scala" % "sbt-scalafix" % "0.14.10")

addSbtPlugin("org.scala-js" % "sbt-scalajs" % "1.23.0")
libraryDependencies += ("org.scala-js" %% "scalajs-env-jsdom-nodejs" % "1.1.1")
  .cross(CrossVersion.for3Use2_13)
  .exclude("org.scala-js", "scalajs-env-nodejs_2.13")
  .exclude("org.scala-js", "scalajs-js-envs_2.13")
  .exclude("org.scala-js", "scalajs-logging_2.13")

addSbtPlugin("org.scala-native" % "sbt-scala-native" % "0.5.12")

addSbtPlugin("com.typesafe" % "sbt-mima-plugin" % "1.2.0")
addSbtPlugin("com.github.sbt" % "sbt-java-formatter" % "0.13.1")

libraryDependencies += "com.google.cloud" % "google-cloud-storage" % "2.71.0"

scalacOptions ++= Seq("-deprecation", "-Werror")
