package io.github.gitbucket.ci.controller

import gitbucket.core.controller.ControllerBase
import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.service.{AccountService, RepositoryService}
import io.github.gitbucket.ci.model.CIConfig
import io.github.gitbucket.ci.service.CIService
import org.slf4j.LoggerFactory

/**
 * Pre-action guards for the per-repository site-administrator switches. Rejection happens before
 * the route performs any change, so no database row, file, merge or build is created.
 */
trait CIAdminGuard { self: ControllerBase with CIService with AccountService with RepositoryService =>

  private lazy val guardLogger = LoggerFactory.getLogger(getClass)

  private def jsonEscape(value: String): String =
    value.flatMap {
      case '"'  => "\\\""
      case '\\' => "\\\\"
      case c if c < ' ' => " "
      case c => c.toString
    }

  /** Halts the request with 403, as JSON for /api/ routes and as a plain page for web routes. */
  protected def rejectRequest(message: String): Nothing = {
    val path = request.getRequestURI.substring(request.getContextPath.length)
    if(path.startsWith("/api/")){
      response.setContentType("application/json; charset=utf-8")
      halt(403, s"""{"message":"${jsonEscape(message)}"}""")
    }else{
      response.setContentType("text/html; charset=utf-8")
      halt(403, s"<html><body><h1>403 Forbidden</h1><p>${message.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")}</p></body></html>")
    }
  }

  protected def guardAdminOnly(owner: String, repository: String, restricted: CIConfig => Boolean,
                               message: String, logMessage: => String)(implicit s: Session): Unit = {
    context.loginAccount.foreach { account =>
      if(!account.isAdmin && loadCIConfig(owner, repository).exists(restricted)){
        guardLogger.info(logMessage)
        rejectRequest(message)
      }
    }
  }

  /** Path segments of the current request below the context path, without empty segments. */
  protected def pathParts: Seq[String] =
    request.getRequestURI.substring(request.getContextPath.length).split("/").filter(_.nonEmpty).toSeq

  protected def currentUserName: String =
    context.loginAccount.map(_.userName).getOrElse("")
}
