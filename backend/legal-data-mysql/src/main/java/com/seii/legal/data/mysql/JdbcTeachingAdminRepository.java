package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.ImportRecord;
import com.seii.legal.data.entity.ImportRow;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.StudentAccountResult;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.TeachingAdminRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.core.type.TypeReference;

@Repository
public class JdbcTeachingAdminRepository implements TeachingAdminRepository {
    private static final TypeReference<List<ImportRow>> IMPORT_ROWS = new TypeReference<>() {};
    private static final RowMapper<TeachingClass> TEACHING_CLASS = (rs, index) -> new TeachingClass(
            rs.getString("class_id"), rs.getString("class_code"), rs.getString("name"),
            rs.getString("teacher_id"), rs.getString("term"), rs.getObject("created_at", LocalDateTime.class));

    private static final RowMapper<ClassMember> CLASS_MEMBER = (rs, index) -> new ClassMember(
            rs.getString("class_id"), rs.getString("student_id"), rs.getString("student_no"),
            rs.getObject("joined_at", LocalDateTime.class), rs.getString("status"));

    private static final RowMapper<ImportRecord> IMPORT_RECORD = (rs, index) -> new ImportRecord(
            rs.getString("import_id"), rs.getString("operator_id"),
            rs.getObject("imported_at", LocalDateTime.class), rs.getInt("class_count"),
            rs.getInt("student_count"), JsonLists.decode(rs.getString("failures"), IMPORT_ROWS),
            rs.getString("file_id"), rs.getString("result_file_id"));

    private final JdbcTemplate jdbc;
    private final AccountRepository accounts;

    public JdbcTeachingAdminRepository(JdbcTemplate jdbc, AccountRepository accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    @Override
    @Transactional
    public String saveClass(TeachingClass teachingClass) {
        String id = JdbcRows.id(teachingClass.classId());
        try {
            jdbc.update("""
                    INSERT INTO teaching_class
                        (class_id, class_code, name, teacher_id, term, created_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    id, teachingClass.classCode(), teachingClass.name(), teachingClass.teacherId(), teachingClass.term(),
                    teachingClass.createdAt());
            return id;
        } catch (DuplicateKeyException duplicate) {
            String existing = jdbc.queryForList("SELECT class_id FROM teaching_class WHERE class_code=? FOR UPDATE",
                    String.class, teachingClass.classCode()).stream().findFirst()
                    .orElseThrow(() -> new DataConflictException("班级标识已存在"));
            jdbc.update("UPDATE teaching_class SET name=?, teacher_id=?, term=? WHERE class_id=?",
                    teachingClass.name(), teachingClass.teacherId(), teachingClass.term(), existing);
            return existing;
        }
    }

    @Override
    public Optional<TeachingClass> findClass(String classId) {
        return jdbc.query("SELECT * FROM teaching_class WHERE class_id=?",
                TEACHING_CLASS, classId).stream().findFirst();
    }

    @Override
    public Optional<TeachingClass> findClassByCode(String classCode) {
        return jdbc.query("SELECT * FROM teaching_class WHERE class_code=?",
                TEACHING_CLASS, classCode).stream().findFirst();
    }

    @Override
    public PageResult<TeachingClass> findClasses(String term, String teacherId, int page, int size) {
        return JdbcRows.page(jdbc, TEACHING_CLASS,
                "teaching_class WHERE (? IS NULL OR term=?) AND (? IS NULL OR teacher_id=?)",
                "class_code, class_id", page, size, term, term, teacherId, teacherId);
    }

    private void lockStudent(String studentId) {
        if (jdbc.queryForList("SELECT account_id FROM user_account WHERE account_id=? FOR UPDATE",
                String.class, studentId).isEmpty()) throw new DataConflictException("学生账号不存在");
    }

    private Optional<ClassMember> activeMember(String studentId) {
        return jdbc.query("SELECT * FROM class_membership WHERE current_student=? FOR UPDATE",
                CLASS_MEMBER, studentId).stream().findFirst();
    }

    private void joinClass(String classId, String studentId, String studentNo, LocalDateTime time, String status) {
        jdbc.update("INSERT INTO class_membership(class_id,student_id,student_no,joined_at,status) VALUES (?,?,?,?,?)",
                classId, studentId, studentNo, time, status);
    }

    @Override
    @Transactional
    public void saveClassMember(String classId, String studentId, String studentNo, LocalDateTime joinedAt, String status) {
        lockStudent(studentId);
        var current = activeMember(studentId);
        if (current.isEmpty()) {
            joinClass(classId, studentId, studentNo, joinedAt, status);
        } else if (classId.equals(current.get().classId())) {
            jdbc.update("UPDATE class_membership SET student_no=?, status=? WHERE current_student=?", studentNo, status, studentId);
        } else {
            throw new DataConflictException("学生已在其他班级，请办理转班");
        }
    }

    @Override
    public List<ClassMember> findClassMembers(String classId) {
        return jdbc.query("SELECT * FROM class_membership WHERE class_id=? AND left_at IS NULL ORDER BY student_no,student_id",
                CLASS_MEMBER, classId);
    }

    @Override
    @Transactional
    public void transferClass(String studentId, String fromClassId, String toClassId, LocalDateTime time) {        lockStudent(studentId);
        var member = activeMember(studentId).orElseThrow(() -> new DataConflictException("原班级成员不存在"));
        if (toClassId.equals(member.classId())) return;
        if (!fromClassId.equals(member.classId()) || time.isBefore(member.joinedAt())) {
            throw new DataConflictException("原班级或转班时间不匹配");
        }
        jdbc.update("UPDATE class_membership SET left_at=?, status='TRANSFERRED' WHERE current_student=?", time, studentId);
        joinClass(toClassId, studentId, member.studentNo(), time, "ACTIVE");
    }

    @Override
    @Transactional
    public void removeClassMember(String studentId, LocalDateTime time) {
        jdbc.update("""
                UPDATE class_membership SET left_at=?, status='REMOVED'
                WHERE current_student=?
                """, time, studentId);
    }

    @Override
    public String saveImportRecord(ImportRecord record) {
        String id = JdbcRows.id(record.importId());
        jdbc.update("""
                INSERT INTO class_import
                    (import_id, operator_id, imported_at, class_count, student_count, failures,
                     file_id, result_file_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id, record.operatorId(), record.importedAt(), record.classCount(), record.studentCount(),
                JsonLists.encode(record.failures()), record.fileId(), record.resultFileId());
        return id;
    }

    @Override
    public Optional<ImportRecord> findImportRecord(String importId) {
        return jdbc.query("SELECT * FROM class_import WHERE import_id=?",
                IMPORT_RECORD, importId).stream().findFirst();
    }

    @Override
    public Optional<TeachingClass> findClassByStudentId(String studentId) {
        return jdbc.query("SELECT * FROM teaching_class WHERE class_id=(SELECT class_id FROM class_membership WHERE current_student=?)",
                TEACHING_CLASS, studentId).stream().findFirst();
    }

    private Optional<Account> findByNumber(String number, IdentityType identity) {
        return accounts.findByAccount(number).filter(account -> account.roles().stream().anyMatch(role ->
                role.system() == SystemType.TEACHING && identity.name().equals(role.code())));
    }

    @Override
    public Optional<Account> findByStudentNo(String studentNo) {
        return findByNumber(studentNo, IdentityType.STUDENT);
    }

    @Override
    public Optional<Account> findByTeacherNo(String teacherNo) {
        return findByNumber(teacherNo, IdentityType.TEACHER);
    }

    @Override
    @Transactional
    public StudentAccountResult createStudentAccount(String studentNo, String name, String classId) {
        String password = UUID.randomUUID().toString();
        String accountId;
        try {
            accountId = accounts.save(new Account(null, studentNo, password, name, null, AccountStatus.ENABLED,
                    List.of(new Role("STUDENT", "学生", SystemType.TEACHING))));
        } catch (DataConflictException conflict) {
            var existing = jdbc.queryForList("""
                    SELECT account_id FROM user_account WHERE login_name=?
                      AND JSON_CONTAINS(roles, JSON_OBJECT('code','STUDENT','system','TEACHING')) FOR SHARE
                    """, String.class, studentNo);
            if (existing.isEmpty()) throw conflict;
            return new StudentAccountResult(existing.get(0), null, null, false);
        }
        if (classId != null) joinClass(classId, accountId, studentNo, LocalDateTime.now(), "ACTIVE");
        return new StudentAccountResult(accountId, password, null, true);
    }
}
