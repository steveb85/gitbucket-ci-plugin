package io.github.gitbucket.ci.controller

import gitbucket.core.api.{ApiRelease, CreateARelease, JsonFormat}
import gitbucket.core.controller.{Context, ReleaseController}
import gitbucket.core.model.Account
import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.util.Implicits.context2ApiJsonFormatContext
import gitbucket.core.util.RepositoryName
import io.github.gitbucket.ci.service.{CIReleaseTrigger, CIService}
import org.scalatra.BadRequest
import org.slf4j.LoggerFactory

import scala.util.control.NonFatal

/**
 * Replaces GitBucket's ReleaseController. Creating a release queues a build of the tagged
 * commit when the repository has "Build on release" enabled, notifies the CD plugin's release
 * listener when present, and manages release admin-only restrictions.
 */
class CIReleaseController extends ReleaseController with CIService with CIAdminGuard {

  private val logger = LoggerFactory.getLogger(classOf[CIReleaseController])

  // Guard every route that creates, edits or deletes a release. Viewing releases and downloading
  // assets stay open to everyone; these filters stop the request before its action runs.
  before("/:owner/:repository/releases/*/create") { guardReleaseAdmin() }
  before("/:owner/:repository/releases/*/edit")   { guardReleaseAdmin() }
  before("/:owner/:repository/releases/*/delete") { guardReleaseAdmin() }

  override def createRelease(owner: String, repository: String, name: String, content: Option[String],
                             tag: String, loginAccount: Account)
                            (implicit context: Context, s: Session): Int = {
    val result = super.createRelease(owner, repository, name, content, tag, loginAccount)
    CIReleaseTrigger.trigger(owner, repository, tag, name, loginAccount.userName)
    notifyCDRelease(owner, repository, tag, name, loginAccount)
    result
  }

  /**
   * Optional listener attribute set by the CD plugin. The CD plugin's fallback release controller
   * cannot see release events when this controller handles the release routes, so notify it here
   * without creating a compile-time dependency between the plugins.
   */
  private def notifyCDRelease(owner: String, repository: String, tag: String, name: String, loginAccount: Account): Unit = {
    try {
      Option(request.getServletContext)
        .flatMap(ctx => Option(ctx.getAttribute("gitbucket-cd-release-listener")))
        .foreach { listener =>
          val method = listener.getClass.getMethod(
            "releaseCreated",
            classOf[String], classOf[String], classOf[String], classOf[String], classOf[String]
          )
          method.invoke(listener, owner, repository, tag, name, loginAccount.userName)
        }
    } catch {
      case NonFatal(e) => logger.warn(s"CI: could not notify the CD plugin about release $tag in $owner/$repository", e)
    }
  }

  // Same as ApiReleaseControllerBase's create route; the core API creates releases without
  // going through ReleaseController, so it is repeated here to reach the createRelease override.
  post("/api/v3/repos/:owner/:repository/releases")(writableUsersOnly { repository =>
    import gitbucket.core.util.Implicits.request2Session
    extractFromJsonBody[CreateARelease].map { data =>
      guardReleaseAdminFor(repository.owner, repository.name, data.tag_name)
      createRelease(
        repository.owner,
        repository.name,
        data.name.getOrElse(data.tag_name),
        data.body,
        data.tag_name,
        context.loginAccount.get
      )
      val release = getRelease(repository.owner, repository.name, data.tag_name).get
      val assets = getReleaseAssets(repository.owner, repository.name, data.tag_name)
      JsonFormat(ApiRelease(release, assets, context.loginAccount.get, RepositoryName(repository)))
    } getOrElse BadRequest()
  })

  private def guardReleaseAdmin(): Unit = {
    import gitbucket.core.util.Implicits.request2Session
    val parts = pathParts
    if(parts.length >= 5){
      // /:owner/:repository/releases/<tag>/<create|edit|delete>
      val tag = parts.slice(3, parts.length - 1).mkString("/")
      guardReleaseAdminFor(parts(0), parts(1), tag)
    }
  }

  private def guardReleaseAdminFor(owner: String, repository: String, tag: String)(implicit s: Session): Unit = {
    guardAdminOnly(owner, repository, _.restrictReleasesToAdmins,
      "Only site administrators can manage releases.",
      s"CI: release $tag in $owner/$repository rejected for $currentUserName — release management is restricted to site administrators")
  }
}
