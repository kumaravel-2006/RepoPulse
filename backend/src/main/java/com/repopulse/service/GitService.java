package com.repopulse.service;

import org.eclipse.jgit.api.CloneCommand;
import org.eclipse.jgit.api.FetchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.springframework.stereotype.Service;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.util.io.DisabledOutputStream;
import com.repopulse.dto.CommitInfo;
import com.repopulse.dto.PullRequestChangedFile;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

@Service
public class GitService {

    public String cloneRepository(
            String cloneUrl,
            String localPath) throws Exception {
        return cloneRepository(cloneUrl, localPath, null);
    }

    public String cloneRepository(
            String cloneUrl,
            String localPath,
            String accessToken) throws Exception {

        File directory = new File(localPath);
        CloneCommand cloneCommand = Git.cloneRepository()
                .setURI(cloneUrl)
                .setDirectory(directory);

        UsernamePasswordCredentialsProvider credentials = buildCredentialsProvider(accessToken);
        if (credentials != null) {
            cloneCommand.setCredentialsProvider(credentials);
        }

        try (Git ignored = cloneCommand.call()) {
            return directory.getAbsolutePath();
        }
    }

    public String clonePullRequestHead(
            String cloneUrl,
            String localPath,
            int prNumber,
            String headSha,
            String accessToken) throws Exception {

        File directory = new File(localPath);
        CloneCommand cloneCommand = Git.cloneRepository()
                .setURI(cloneUrl)
                .setDirectory(directory);

        UsernamePasswordCredentialsProvider credentials = buildCredentialsProvider(accessToken);
        if (credentials != null) {
            cloneCommand.setCredentialsProvider(credentials);
        }

        try (Git git = cloneCommand.call()) {
            if (headSha != null && !headSha.isBlank()) {
                ObjectId resolved = git.getRepository().resolve(headSha);
                if (resolved == null) {
                    FetchCommand fetch = git.fetch()
                            .setRemote("origin")
                            .setRefSpecs(new RefSpec(
                                    "+refs/pull/" + prNumber + "/head:refs/remotes/origin/pr/" + prNumber
                            ));
                    if (credentials != null) {
                        fetch.setCredentialsProvider(credentials);
                    }
                    fetch.call();
                }
                git.checkout().setName(headSha).call();
            }
            return directory.getAbsolutePath();
        }
    }

    private UsernamePasswordCredentialsProvider buildCredentialsProvider(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return null;
        }
        return new UsernamePasswordCredentialsProvider("x-access-token", accessToken);
    }

    public List<PullRequestChangedFile> readChangedFiles(
            String localPath,
            String baseSha,
            String headSha) throws Exception {

        try (Git git = Git.open(new File(localPath))) {
            Repository repository = git.getRepository();
            ObjectId oldCommit = repository.resolve(baseSha);
            ObjectId newCommit = repository.resolve(headSha);
            if (oldCommit == null || newCommit == null) {
                return List.of();
            }

            try (RevWalk walk = new RevWalk(repository)) {
                RevCommit oldCommitObject = walk.parseCommit(oldCommit);
                RevCommit newCommitObject = walk.parseCommit(newCommit);

                CanonicalTreeParser oldTree = new CanonicalTreeParser();
                oldTree.reset(repository.newObjectReader(), oldCommitObject.getTree());

                CanonicalTreeParser newTree = new CanonicalTreeParser();
                newTree.reset(repository.newObjectReader(), newCommitObject.getTree());

                try (DiffFormatter formatter = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
                    formatter.setRepository(repository);
                    List<DiffEntry> diffs = formatter.scan(oldTree, newTree);
                    List<PullRequestChangedFile> changedFiles = new ArrayList<>();
                    for (DiffEntry diff : diffs) {
                        String path = diff.getChangeType() == DiffEntry.ChangeType.DELETE
                                ? diff.getOldPath()
                                : diff.getNewPath();
                        String status = switch (diff.getChangeType()) {
                            case ADD, COPY -> "added";
                            case DELETE -> "removed";
                            case RENAME -> "renamed";
                            default -> "modified";
                        };
                        changedFiles.add(new PullRequestChangedFile(path, status, 0, 0));
                    }
                    return changedFiles;
                }
            }
        }
    }
    public List<String> readBranches(String localPath) throws Exception {

        try (Git git = Git.open(new File(localPath))) {

            return git.branchList()
                    .call()
                    .stream()
                    .map(ref -> ref.getName())
                    .toList();
        }
    }
    public List<CommitInfo> readCommits(
            String localPath) throws Exception {

        try (Git git = Git.open(new File(localPath))) {

            Iterable<RevCommit> commits =
                    git.log().call();

            List<CommitInfo> result =
                    new ArrayList<>();

            for (RevCommit commit : commits) {

                result.add(
                        new CommitInfo(
                                commit.name(),
                                commit.getAuthorIdent().getName(),
                                commit.getShortMessage(),
                                commit.getAuthorIdent()
                                        .getWhen()
                                        .toInstant()
                        )
                );
            }

            return result;
        }
    }

    public List<String> readDiff(
            String localPath,
            String oldCommitId,
            String newCommitId) throws Exception {

        try (Git git = Git.open(new File(localPath))) {

            Repository repository = git.getRepository();

            ObjectId oldCommit =
                    repository.resolve(oldCommitId);

            ObjectId newCommit =
                    repository.resolve(newCommitId);

            try (RevWalk walk = new RevWalk(repository)) {

                RevCommit oldCommitObject =
                        walk.parseCommit(oldCommit);

                RevCommit newCommitObject =
                        walk.parseCommit(newCommit);

                CanonicalTreeParser oldTree =
                        new CanonicalTreeParser();

                oldTree.reset(
                        repository.newObjectReader(),
                        oldCommitObject.getTree());

                CanonicalTreeParser newTree =
                        new CanonicalTreeParser();

                newTree.reset(
                        repository.newObjectReader(),
                        newCommitObject.getTree());

                try (DiffFormatter formatter =
                             new DiffFormatter(
                                     DisabledOutputStream.INSTANCE)) {

                    formatter.setRepository(repository);

                    List<DiffEntry> diffs =
                            formatter.scan(
                                    oldTree,
                                    newTree);

                    List<String> result =
                            new ArrayList<>();

                    for (DiffEntry diff : diffs) {

                        result.add(
                                diff.getChangeType()
                                        + " : "
                                        + diff.getNewPath()
                        );
                    }

                    return result;
                }
            }
        }
    }
}