package com.seii.legal.function.support;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.data.repository.TeachingRepository;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 文件下载的对象级授权。
 *
 * <p>文件不能只按 id 任意下载。以下关系之一成立才允许读取：</p>
 * <ul>
 *   <li>上传者本人；</li>
 *   <li>管理员（当前会话身份为 ADMIN）；</li>
 *   <li>文件被文书引用：文书上传者或包含该文书的任务参与者（发布者/标注员/仲裁员）；</li>
 *   <li>文件被学习材料引用：材料创建者、班级任课教师、班级在册学生、教学管理员。</li>
 * </ul>
 */
@Component
public class FileAccessPolicy {

    private final DocumentRepository documentRepository;
    private final TeachingRepository teachingRepository;
    private final TeachingAdminRepository teachingAdminRepository;
    private final TaskRepository taskRepository;

    public FileAccessPolicy(
            DocumentRepository documentRepository,
            TeachingRepository teachingRepository,
            TeachingAdminRepository teachingAdminRepository,
            TaskRepository taskRepository) {
        this.documentRepository = documentRepository;
        this.teachingRepository = teachingRepository;
        this.teachingAdminRepository = teachingAdminRepository;
        this.taskRepository = taskRepository;
    }

    public boolean canAccess(LoginUser user, Account account, StoredFile file) {
        if (user == null || account == null || file == null) {
            return false;
        }
        String accountId = account.accountId();
        if (accountId != null && accountId.equals(file.uploaderId())) {
            return true;
        }
        IdentityType identity = user.identity();
        if (identity == IdentityType.ADMIN) {
            return true;
        }

        Document document = documentRepository.findByFileId(file.fileId()).orElse(null);
        if (document != null) {
            if (accountId != null && accountId.equals(document.uploaderId())) {
                return true;
            }
            return taskRepository.isDocumentParticipant(accountId, document.documentId());
        }

        List<LearningMaterial> materials = teachingRepository.findMaterialsByFileId(file.fileId());
        if (materials.isEmpty()) {
            return false;
        }
        if (identity == IdentityType.TEACHING_ADMIN) {
            return true;
        }
        for (LearningMaterial material : materials) {
            if (accountId != null && accountId.equals(material.createdBy())) {
                return true;
            }
            if (canAccessClass(material.classId(), accountId)) {
                return true;
            }
        }
        return false;
    }

    private boolean canAccessClass(String classId, String accountId) {
        if (classId == null || classId.isBlank() || accountId == null || accountId.isBlank()) {
            return false;
        }
        TeachingClass teachingClass = teachingAdminRepository.findClass(classId).orElse(null);
        if (teachingClass != null && accountId.equals(teachingClass.teacherId())) {
            return true;
        }
        List<ClassMember> members = teachingAdminRepository.findClassMembers(classId);
        return members.stream()
                .anyMatch(member -> member != null && accountId.equals(member.studentId()));
    }
}
