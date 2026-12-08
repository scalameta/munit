package munit.internal

import scala.language.reflectiveCalls

object Compat {
  def productElementNames(p: Product): Iterator[String] = p.productElementNames
  def collectionClassName(i: Iterable[?]): String = i
    .asInstanceOf[{ def collectionClassName: String }].collectionClassName
}
