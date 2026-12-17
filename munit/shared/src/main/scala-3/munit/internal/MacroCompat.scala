package munit.internal

import munit.{Clue, Location}

import scala.language.experimental.macros
import scala.quoted.*

object MacroCompat {
  private val workingDirectory: String = {
    val sep = java.io.File.separator
    val cwd = sys.props("user.dir")
    if (cwd.endsWith(sep)) cwd else cwd + sep
  }

  trait LocationMacro {
    implicit inline def generate: Location = ${ locationImpl() }
    implicit def generate: Location = macro MacroCompatScala2.locationImpl
  }

  def locationImpl()(using Quotes): Expr[Location] = {
    import quotes.reflect.*
    val pos = Position.ofMacroExpansion
    val path0 = pos.sourceFile.getJPath.map(_.toString())
      .getOrElse(pos.sourceFile.path)
    val relativePath =
      if (path0.startsWith(workingDirectory)) path0.drop(workingDirectory.length)
      else path0
    val startLine = pos.startLine + 1
    '{ new Location(${ Expr(relativePath) }, ${ Expr(startLine) }) }
  }

  trait ClueMacro {
    implicit inline def generate[T](value: T): Clue[T] = ${ clueImpl('value) }
    implicit def generate[T](value: T): Clue[T] = macro
      MacroCompatScala2.clueImpl
  }

  def clueImpl[T: Type](value: Expr[T])(using Quotes): Expr[Clue[T]] = {
    import quotes.reflect.*
    val source = value.asTerm.pos.sourceCode.getOrElse("")
    val valueType = TypeTree.of[T].show(using Printer.TreeShortCode)
    '{ new Clue(${ Expr(source) }, $value, ${ Expr(valueType) }) }
  }

  trait CompileErrorMacro {

    /**
     * Return compilation errors as `String`.
     *
     * Note: for reproducible results set `-pagewidth` scalac option to a fixed value, eg 80.
     * @param code scala code that should not compile
     * @return formatted errors
     */
    transparent inline def compileErrors(inline code: String): String = {
      val errors = scala.compiletime.testing.typeCheckErrors(code)
      errors.map { error =>
        // Error.column counts from zero
        val indent = " " * error.column
        val trimMessage = error.message.linesIterator
          .map(line => if (line.matches(" +")) "" else line).mkString("\n")
        val separator = if (error.message.contains('\n')) "\n" else " "
        s"error:$separator$trimMessage\n${error.lineContent}\n$indent^"
      }.mkString("\n")
    }
    def compileErrors(code: String): String = macro
      MacroCompatScala2.compileErrorsImpl
  }

}
