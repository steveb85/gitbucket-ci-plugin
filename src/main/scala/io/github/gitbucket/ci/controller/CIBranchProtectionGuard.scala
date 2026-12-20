package io.github.gitbucket.ci.controller

import gitbucket.core.controller.ControllerBase
import gitbucket.core.model.CommitState
import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.service.{AccountService, CommitStatusService, ProtectedBranchService, PullRequestService, RepositoryService}
import org.slf4j.LoggerFactory

object CIBranchProtectionGuard {

  /**
   * Pure merge-permission decision used by the web and API merge guards: returns the reason the
   * merge is blocked, or None when branch protection allows it.
   */
  def mergeBlockReason(
    branch: String,
    pushAllowed: Boolean,
    statusCheckRequired: Boolean,
    requiredContexts: Seq[String],
    passedContexts: Set[String]
  ): Option[String] = {
    if(!pushAllowed){
      Some(s"You do not have permission to merge into $branch (branch protection).")
    }else if(statusCheckRequired){
      val missing = requiredContexts.filterNot(passedContexts.contains)
      if(missing.nonEmpty){
        Some(s"Required status checks must pass before merging into $branch: ${missing.mkString(", ")}")
      }else{
        None
      }
    }else{
      None
    }
  }

}

/**
 * Enforces GitBucket branch protection on pull request merges. GitBucket 4.48 only disables the
 * merge button in the web merge guide; the web merge route and the API merge route do not check
 * required status contexts or push restrictions, so the plugin checks both before the merge runs.
 */
trait CIBranchProtectionGuard { self: ControllerBase with CIAdminGuard with AccountService with RepositoryService
  with PullRequestService with ProtectedBranchService with CommitStatusService =>

  private lazy val branchProtectionLogger = LoggerFactory.getLogger(getClass)

  protected def guardProtectedBranchMerge(owner: String, repository: String, issueId: Int): Unit = {
    import gitbucket.core.util.Implicits.request2Session
    context.loginAccount.foreach { account =>
      getPullRequest(owner, repository, issueId).foreach { case (issue, pullreq) =>
        if(!issue.closed){
          val protection = getProtectedBranchInfo(owner, repository, pullreq.branch)
          if(protection.enabled){
            val statusCheckRequired = protection.needStatusCheck(account.userName)
            val passedContexts =
              if(statusCheckRequired){
                getCommitStatuses(owner, repository, pullreq.commitIdTo)
                  .filter(_.state == CommitState.SUCCESS)
                  .map(_.context)
                  .toSet
              }else{
                Set.empty[String]
              }
            CIBranchProtectionGuard.mergeBlockReason(
              branch = pullreq.branch,
              pushAllowed = protection.isPushAllowed(account.userName),
              statusCheckRequired = statusCheckRequired,
              requiredContexts = protection.contexts.getOrElse(Nil),
              passedContexts = passedContexts
            ).foreach { reason =>
              branchProtectionLogger.info(
                s"CI: pull request #$issueId merge into $owner/$repository@${pullreq.branch} rejected for ${account.userName} — $reason")
              rejectRequest(reason)
            }
          }
        }
      }
    }
  }

}
