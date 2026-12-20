package io.github.gitbucket.ci.controller

import gitbucket.core.controller.ApiController
import gitbucket.core.model.Profile.profile.blockingApi._
import io.github.gitbucket.ci.service.CIService

/**
 * Serves the GitHub-compatible API routes so per-repository site-administrator guards and branch
 * protection on PR merges can reject matching API requests before the core handler makes any change.
 */
class CIGuardApiController extends ApiController
  with CIService with CIAdminGuard with CIBranchProtectionGuard {

  before("/api/v3/repos/:owner/:repository/releases/:tag") {
    val method = request.getMethod.toUpperCase
    if(method == "PATCH" || method == "DELETE"){
      import gitbucket.core.util.Implicits.request2Session
      guardApiRelease(method)
    }
  }

  before("/api/v3/repos/:owner/:repository/releases/:tag/assets") {
    if(request.getMethod.equalsIgnoreCase("POST")){
      import gitbucket.core.util.Implicits.request2Session
      guardApiRelease("POST")
    }
  }

  before("/api/v3/repos/:owner/:repository/pulls/:id/merge") {
    if(request.getMethod.equalsIgnoreCase("PUT")){
      import gitbucket.core.util.Implicits.request2Session
      val parts = pathParts
      if(parts.length >= 8){
        // /api/v3/repos/:owner/:repository/pulls/:id/merge
        val owner = parts(3)
        val repository = parts(4)
        parts(6).toIntOption.foreach { issueId =>
          // GitBucket 4.48's API merge route is referrersOnly and does not check write access.
          context.loginAccount.foreach { account =>
            if(!hasDeveloperRole(owner, repository, Some(account))){
              rejectRequest("You do not have permission to merge pull requests in this repository.")
            }
          }
          guardProtectedBranchMerge(owner, repository, issueId)
        }
      }
    }
  }

  private def guardApiRelease(method: String)(implicit s: Session): Unit = {
    val parts = pathParts
    // /api/v3/repos/:owner/:repository/releases/:tag[/assets]
    if(parts.length >= 7){
      val owner = parts(3)
      val repository = parts(4)
      val end = if(parts.last == "assets") parts.length - 1 else parts.length
      val tag = parts.slice(6, end).mkString("/")
      guardAdminOnly(owner, repository, _.restrictReleasesToAdmins,
        "Only site administrators can manage releases.",
        s"CI: release $tag in $owner/$repository rejected for $currentUserName — $method release management is restricted to site administrators")
    }
  }

}
