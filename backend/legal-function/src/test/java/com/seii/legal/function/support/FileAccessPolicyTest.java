package com.seii.legal.function.support;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.data.repository.TeachingRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FileAccessPolicyTest {

    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final TeachingRepository teaching = mock(TeachingRepository.class);
    private final TeachingAdminRepository teachingAdmin = mock(TeachingAdminRepository.class);
    private final TaskRepository tasks = mock(TaskRepository.class);
    private final FileAccessPolicy policy =
            new FileAccessPolicy(documents, teaching, teachingAdmin, tasks);

    private final Account account = new Account("u1", "alice", "pw", "Alice", "课程组",
            AccountStatus.ENABLED, List.of(new Role("STUDENT", "学生", SystemType.TEACHING)));
    private final LoginUser student = new LoginUser("u1", SystemType.TEACHING,
            IdentityType.STUDENT, "cred", LocalDateTime.now().plusHours(1));

    @BeforeEach
    void defaults() {
        when(documents.findByFileId("f1")).thenReturn(Optional.empty());
        when(teaching.findMaterialsByFileId("f1")).thenReturn(List.of());
        when(teachingAdmin.findClass("c1")).thenReturn(Optional.empty());
        when(teachingAdmin.findClassMembers("c1")).thenReturn(List.of());
    }

    @Test
    void uploaderCanAlwaysReadOwnFile() {
        assertTrue(policy.canAccess(student, account, file("f1", "u1")));
    }

    @Test
    void unrelatedLoggedInUserCannotReadFile() {
        assertFalse(policy.canAccess(student, account, file("f1", "u2")));
    }

    @Test
    void documentUploaderAndTaskParticipantCanReadReferencedFile() {
        when(documents.findByFileId("f1")).thenReturn(Optional.of(document("d1", "u2")));
        when(tasks.isDocumentParticipant("u1", "d1")).thenReturn(true);

        assertTrue(policy.canAccess(student, account, file("f1", "u2")));
    }

    @Test
    void documentWithoutParticipantRelationshipIsDenied() {
        when(documents.findByFileId("f1")).thenReturn(Optional.of(document("d1", "u2")));
        when(tasks.isDocumentParticipant("u1", "d1")).thenReturn(false);

        assertFalse(policy.canAccess(student, account, file("f1", "u2")));
    }

    @Test
    void classMemberCanReadMaterialAttachment() {
        when(teaching.findMaterialsByFileId("f1"))
                .thenReturn(List.of(material("c1", "teacher-1")));
        when(teachingAdmin.findClassMembers("c1"))
                .thenReturn(List.of(new ClassMember("c1", "u1", "20250001",
                        LocalDateTime.now(), "ACTIVE")));

        assertTrue(policy.canAccess(student, account, file("f1", "teacher-1")));
    }

    @Test
    void classTeacherCanReadMaterialAttachment() {
        when(teaching.findMaterialsByFileId("f1"))
                .thenReturn(List.of(material("c1", "teacher-1")));
        when(teachingAdmin.findClass("c1")).thenReturn(Optional.of(
                new TeachingClass("c1", "C01", "一班", "u1", "2026", LocalDateTime.now())));

        assertTrue(policy.canAccess(student, account, file("f1", "teacher-1")));
    }

    @Test
    void otherClassMemberCannotReadMaterialAttachment() {
        when(teaching.findMaterialsByFileId("f1"))
                .thenReturn(List.of(material("c2", "teacher-1")));
        when(teachingAdmin.findClass("c2")).thenReturn(Optional.empty());
        when(teachingAdmin.findClassMembers("c2")).thenReturn(List.of());

        assertFalse(policy.canAccess(student, account, file("f1", "teacher-1")));
    }

    private static StoredFile file(String id, String uploader) {
        return new StoredFile(id, "a.txt", "txt", "x".getBytes(),
                uploader, LocalDateTime.now(), "OTHER", null);
    }

    private static Document document(String id, String uploader) {
        return new Document(id, "文书", "case-1", "DOC", "content", "f1", uploader,
                LocalDateTime.now(), null, SystemType.ANNOTATION, "", "0,0");
    }

    private static LearningMaterial material(String classId, String creator) {
        return new LearningMaterial("m1", "材料", "", List.of(), "f1", classId,
                "已发布", creator, LocalDateTime.now(), "讲义", "v1", LocalDateTime.now());
    }
}
