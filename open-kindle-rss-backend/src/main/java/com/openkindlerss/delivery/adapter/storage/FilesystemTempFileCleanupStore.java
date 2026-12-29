package com.openkindlerss.delivery.adapter.storage;

import com.openkindlerss.config.DeliveryProperties;
import com.openkindlerss.config.DeliverySafetyProperties;
import com.openkindlerss.delivery.application.TempFileCleanupCandidate;
import com.openkindlerss.delivery.application.TempFileCleanupStore;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

/**
 * 基于受控目录的文件系统临时文件清理适配器。
 *
 * <p>仅识别两类由本应用实际产生的遗留临时文件：{@code <artifact-root>/<batchUuid>/.tmp-*.epub}
 * （EPUB 原子写入中断遗留）与实例标记文件同目录的 {@code instance-token-*.tmp}（标记原子写入
 * 中断遗留）。扫描不递归、不跟随符号链接，删除前重新校验目录与普通文件属性及修改时间；
 * 候选 UUID 由受控相对位置确定性派生且不输出真实路径。
 *
 * @author zhangjie
 */
@Component
public class FilesystemTempFileCleanupStore implements TempFileCleanupStore {

    private static final String ARTIFACT_TEMP_PREFIX = ".tmp-";
    private static final String ARTIFACT_TEMP_SUFFIX = ".epub";
    private static final String MARKER_TEMP_PREFIX = "instance-token-";
    private static final String MARKER_TEMP_SUFFIX = ".tmp";
    private static final String CANDIDATE_ID_PREFIX = "open-kindle-rss-temp-file:";

    private final Path artifactRoot;
    private final Path markerFile;

    public FilesystemTempFileCleanupStore(
        DeliveryProperties deliveryProperties,
        DeliverySafetyProperties safetyProperties) {
        this.artifactRoot = Paths.get(deliveryProperties.getArtifactDirectory())
            .toAbsolutePath()
            .normalize();
        this.markerFile = Paths.get(safetyProperties.getInstanceMarkerFile())
            .toAbsolutePath()
            .normalize();
    }

    @Override
    public int countStaleTemporaryFiles(Instant cutoff) {
        if (cutoff == null) {
            throw new IllegalArgumentException("cutoff must not be null");
        }
        return scan(cutoff).size();
    }

    @Override
    public List<TempFileCleanupCandidate> findStaleTemporaryFiles(Instant cutoff, int limit) {
        if (cutoff == null) {
            throw new IllegalArgumentException("cutoff must not be null");
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        List<CandidateEntry> entries = scan(cutoff);
        entries.sort(Comparator.comparing(CandidateEntry::modifiedAt)
            .thenComparing(entry -> entry.candidate().candidateId().toString()));
        int end = Math.min(limit, entries.size());
        List<TempFileCleanupCandidate> result = new ArrayList<>(end);
        for (int index = 0; index < end; index++) {
            result.add(entries.get(index).candidate());
        }
        return result;
    }

    @Override
    public boolean deleteStaleTemporaryFile(TempFileCleanupCandidate candidate, Instant cutoff) {
        if (candidate == null || cutoff == null) {
            return false;
        }
        Path target = resolveCandidate(candidate);
        if (target == null) {
            return false;
        }
        try {
            Path parent = target.getParent();
            if (parent == null) {
                return false;
            }
            BasicFileAttributes parentAttributes = Files.readAttributes(
                parent, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!parentAttributes.isDirectory() || parentAttributes.isSymbolicLink()) {
                return false;
            }
            BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(
                    target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (NoSuchFileException exception) {
                return true;
            }
            if (attributes.isSymbolicLink()
                || !attributes.isRegularFile()
                || !attributes.lastModifiedTime().toInstant().isBefore(cutoff)) {
                return false;
            }
            return Files.deleteIfExists(target);
        } catch (NoSuchFileException exception) {
            return true;
        } catch (IOException | SecurityException exception) {
            return false;
        }
    }

    private List<CandidateEntry> scan(Instant cutoff) {
        List<CandidateEntry> entries = new ArrayList<>();
        scanArtifactTemporaryFiles(cutoff, entries);
        scanMarkerTemporaryFiles(cutoff, entries);
        return entries;
    }

    private void scanArtifactTemporaryFiles(
        Instant cutoff, List<CandidateEntry> entries) {
        if (!isControlledDirectory(artifactRoot)) {
            return;
        }
        try (Stream<Path> batchDirectories = Files.list(artifactRoot)) {
            List<Path> directories = batchDirectories.toList();
            for (Path batchDirectory : directories) {
                BasicFileAttributes directoryAttributes;
                try {
                    directoryAttributes = Files.readAttributes(
                        batchDirectory, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException | SecurityException exception) {
                    continue;
                }
                if (!directoryAttributes.isDirectory() || directoryAttributes.isSymbolicLink()) {
                    continue;
                }
                String batchName = batchDirectory.getFileName().toString();
                if (!isUuidName(batchName)) {
                    continue;
                }
                try (Stream<Path> files = Files.list(batchDirectory)) {
                    for (Path file : files.toList()) {
                        String fileName = file.getFileName().toString();
                        if (!isArtifactTempName(fileName) || isSymbolicLink(file)) {
                            continue;
                        }
                        BasicFileAttributes attributes = readRegularFile(file);
                        if (attributes == null || !attributes.isRegularFile()
                            || !attributes.lastModifiedTime().toInstant().isBefore(cutoff)) {
                            continue;
                        }
                        String relative = batchName + "/" + fileName;
                        entries.add(new CandidateEntry(
                            candidate(
                                TempFileCleanupCandidate.Scope.ARTIFACT, relative),
                            attributes.lastModifiedTime().toInstant()));
                    }
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void scanMarkerTemporaryFiles(
        Instant cutoff, List<CandidateEntry> entries) {
        Path parent = markerFile.getParent();
        if (parent == null || !isControlledDirectory(parent)) {
            return;
        }
        try (Stream<Path> files = Files.list(parent)) {
            for (Path file : files.toList()) {
                String fileName = file.getFileName().toString();
                if (!isMarkerTempName(fileName) || isSymbolicLink(file)) {
                    continue;
                }
                BasicFileAttributes attributes = readRegularFile(file);
                if (attributes == null || !attributes.isRegularFile()
                    || !attributes.lastModifiedTime().toInstant().isBefore(cutoff)) {
                    continue;
                }
                entries.add(new CandidateEntry(
                    candidate(TempFileCleanupCandidate.Scope.INSTANCE_MARKER, fileName),
                    attributes.lastModifiedTime().toInstant()));
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private Path resolveCandidate(TempFileCleanupCandidate candidate) {
        if (candidate.scope() == null || candidate.relativeLocation() == null) {
            return null;
        }
        String relativeLocation = candidate.relativeLocation();
        if (relativeLocation.isBlank()
            || relativeLocation.indexOf('\0') >= 0
            || relativeLocation.contains("\\")) {
            return null;
        }
        TempFileCleanupCandidate expected = candidate(candidate.scope(), relativeLocation);
        if (!expected.candidateId().equals(candidate.candidateId())) {
            return null;
        }
        Path target;
        if (candidate.scope() == TempFileCleanupCandidate.Scope.ARTIFACT) {
            String[] segments = relativeLocation.split("/", -1);
            if (segments.length != 2
                || !isUuidName(segments[0])
                || !isArtifactTempName(segments[1])) {
                return null;
            }
            target = artifactRoot.resolve(segments[0]).resolve(segments[1]).normalize();
            if (!target.startsWith(artifactRoot) || target.equals(artifactRoot)) {
                return null;
            }
            return target;
        }
        if (candidate.scope() == TempFileCleanupCandidate.Scope.INSTANCE_MARKER) {
            if (relativeLocation.contains("/") || !isMarkerTempName(relativeLocation)) {
                return null;
            }
            Path parent = markerFile.getParent();
            if (parent == null) {
                return null;
            }
            target = parent.resolve(relativeLocation).normalize();
            if (!parent.equals(target.getParent()) || target.equals(markerFile)) {
                return null;
            }
            return target;
        }
        return null;
    }

    private static TempFileCleanupCandidate candidate(
        TempFileCleanupCandidate.Scope scope, String relativeLocation) {
        UUID id = UUID.nameUUIDFromBytes(
            (CANDIDATE_ID_PREFIX + scope.name() + ":" + relativeLocation)
                .getBytes(StandardCharsets.UTF_8));
        return new TempFileCleanupCandidate(id, scope, relativeLocation);
    }

    private static boolean isUuidName(String value) {
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean isArtifactTempName(String value) {
        return value.startsWith(ARTIFACT_TEMP_PREFIX)
            && value.endsWith(ARTIFACT_TEMP_SUFFIX)
            && value.length() > ARTIFACT_TEMP_PREFIX.length() + ARTIFACT_TEMP_SUFFIX.length();
    }

    private static boolean isMarkerTempName(String value) {
        return value.startsWith(MARKER_TEMP_PREFIX)
            && value.endsWith(MARKER_TEMP_SUFFIX)
            && value.length() > MARKER_TEMP_PREFIX.length() + MARKER_TEMP_SUFFIX.length();
    }

    private static boolean isControlledDirectory(Path directory) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(
                directory, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attributes.isDirectory() && !attributes.isSymbolicLink();
        } catch (IOException | SecurityException exception) {
            return false;
        }
    }

    private static boolean isSymbolicLink(Path path) {
        try {
            return Files.isSymbolicLink(path);
        } catch (SecurityException exception) {
            return true;
        }
    }

    private static BasicFileAttributes readRegularFile(Path path) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(
                path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink() || !attributes.isRegularFile()) {
                return null;
            }
            return attributes;
        } catch (IOException | SecurityException exception) {
            return null;
        }
    }

    private record CandidateEntry(TempFileCleanupCandidate candidate, Instant modifiedAt) {
    }
}
