package munit.internal

import scala.reflect.Selectable.reflectiveSelectable

object Compat {
  def productElementNames(p: Product): Iterator[String] = p.productElementNames
  def collectionClassName(i: Iterable[?]): String = i
    .asInstanceOf[{ def collectionClassName: String }].collectionClassName
}
