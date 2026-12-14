package com.seii.legal.function.controller;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.function.dto.student.AnswerDetailView;
import com.seii.legal.function.dto.teacher.AnswerPublishCommand;
import com.seii.legal.function.dto.teacher.ClassLearningView;
import com.seii.legal.function.dto.teacher.ExerciseCommand;
import com.seii.legal.function.dto.teacher.FeedbackCommand;
import com.seii.legal.function.dto.teacher.IdResult;
import com.seii.legal.function.dto.teacher.KnowledgePointCommand;
import com.seii.legal.function.dto.teacher.MaterialCommand;
import com.seii.legal.function.dto.teacher.MaterialStatusCommand;
import com.seii.legal.function.dto.teacher.PointDeleteCommand;
import com.seii.legal.function.dto.teacher.QuestionCommand;
import com.seii.legal.function.dto.teacher.QuestionDeleteCommand;
import com.seii.legal.function.dto.teacher.QuestionResult;
import com.seii.legal.function.dto.teacher.QuestionUsageView;
import com.seii.legal.function.dto.teacher.ScoreCommand;
import com.seii.legal.function.dto.teacher.TargetedView;
import com.seii.legal.function.dto.teacher.TeacherAnswerItem;
import com.seii.legal.function.dto.teacher.TeacherExerciseView;
import com.seii.legal.function.dto.teacher.TeacherMaterialView;
import com.seii.legal.function.dto.teacher.ThresholdCommand;
import com.seii.legal.function.dto.teacher.ExerciseWithdrawCommand;
import com.seii.legal.function.service.TeacherAppService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/teacher")
public class TeacherController {

    private final TeacherAppService teacherAppService;

    public TeacherController(TeacherAppService teacherAppService) {
        this.teacherAppService = teacherAppService;
    }

    @GetMapping("/classes")
    public AppResult<List<TeachingClass>> classes(
            @RequestHeader("Authorization") String credential) {
        return teacherAppService.classes(credential);
    }

    @GetMapping("/points")
    public AppResult<PageResult<KnowledgePoint>> points(
            @RequestHeader("Authorization") String credential,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return teacherAppService.points(credential, category, page, size);
    }

    @PostMapping("/points")
    public AppResult<IdResult> savePoint(
            @RequestHeader("Authorization") String credential,
            @RequestBody KnowledgePointCommand command) {
        return teacherAppService.savePoint(credential, command);
    }

    @PostMapping("/points/delete")
    public AppResult<Void> deletePoint(
            @RequestHeader("Authorization") String credential,
            @RequestBody PointDeleteCommand command) {
        return teacherAppService.deletePoint(credential, command);
    }

    @GetMapping("/materials")
    public AppResult<PageResult<TeacherMaterialView>> materials(
            @RequestHeader("Authorization") String credential,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return teacherAppService.materials(credential, status, page, size);
    }

    @PostMapping("/materials")
    public AppResult<IdResult> saveMaterial(
            @RequestHeader("Authorization") String credential,
            @RequestBody MaterialCommand command) {
        return teacherAppService.saveMaterial(credential, command);
    }

    @PostMapping("/materials/status")
    public AppResult<Void> updateMaterialStatus(
            @RequestHeader("Authorization") String credential,
            @RequestBody MaterialStatusCommand command) {
        return teacherAppService.updateMaterialStatus(credential, command);
    }

    @GetMapping("/questions")
    public AppResult<PageResult<Question>> questions(
            @RequestHeader("Authorization") String credential,
            @RequestParam(value = "classId", required = false) String classId,
            @RequestParam(value = "pointId", required = false) String pointId,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return teacherAppService.questions(credential, classId, pointId, page, size);
    }

    @PostMapping("/questions")
    public AppResult<QuestionResult> saveQuestion(
            @RequestHeader("Authorization") String credential,
            @RequestBody QuestionCommand command) {
        return teacherAppService.saveQuestion(credential, command);
    }

    @PostMapping("/questions/delete")
    public AppResult<QuestionUsageView> deleteQuestion(
            @RequestHeader("Authorization") String credential,
            @RequestBody QuestionDeleteCommand command) {
        return teacherAppService.deleteQuestion(credential, command);
    }

    /** 题目被练习任务引用的数量；修改/删除前用于提示“已被 N 个任务使用”。 */
    @GetMapping("/questions/usage")
    public AppResult<QuestionUsageView> questionUsage(
            @RequestHeader("Authorization") String credential,
            @RequestParam("questionId") String questionId) {
        return teacherAppService.questionUsage(credential, questionId);
    }

    @GetMapping("/exercises")
    public AppResult<PageResult<TeacherExerciseView>> exercises(
            @RequestHeader("Authorization") String credential,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return teacherAppService.exercises(credential, status, page, size);
    }

    @PostMapping("/exercises")
    public AppResult<IdResult> saveExercise(
            @RequestHeader("Authorization") String credential,
            @RequestBody ExerciseCommand command) {
        return teacherAppService.saveExercise(credential, command);
    }

    @PostMapping("/exercises/answers")
    public AppResult<Void> publishAnswers(
            @RequestHeader("Authorization") String credential,
            @RequestBody AnswerPublishCommand command) {
        return teacherAppService.publishAnswers(credential, command);
    }

    @PostMapping({"/exercises/withdraw", "/exercises/unpublish"})
    public AppResult<Void> withdrawExercise(
            @RequestHeader("Authorization") String credential,
            @RequestBody ExerciseWithdrawCommand command) {
        return teacherAppService.withdrawExercise(credential, command);
    }

    @GetMapping("/class-learning")
    public AppResult<ClassLearningView> classLearning(
            @RequestHeader("Authorization") String credential,
            @RequestParam(value = "classId", required = false) String classId,
            @RequestParam(value = "studentId", required = false) String studentId,
            @RequestParam(value = "pointId", required = false) String pointId,
            @RequestParam(value = "exerciseId", required = false) String exerciseId) {
        return teacherAppService.classLearning(credential, classId, studentId, pointId, exerciseId);
    }

    @PostMapping("/threshold")
    public AppResult<Void> saveThreshold(
            @RequestHeader("Authorization") String credential,
            @RequestBody ThresholdCommand command) {
        return teacherAppService.saveThreshold(credential, command);
    }

    @GetMapping("/targeted")
    public AppResult<TargetedView> targeted(
            @RequestHeader("Authorization") String credential,
            @RequestParam(value = "classId", required = false) String classId,
            @RequestParam(value = "pointIds", required = false) String pointIds) {
        return teacherAppService.targeted(credential, classId, pointIds);
    }

    @PostMapping("/feedback")
    public AppResult<Void> feedback(
            @RequestHeader("Authorization") String credential,
            @RequestBody FeedbackCommand command) {
        return teacherAppService.feedback(credential, command);
    }

    @PostMapping("/score")
    public AppResult<Void> score(
            @RequestHeader("Authorization") String credential,
            @RequestBody ScoreCommand command) {
        return teacherAppService.score(credential, command);
    }

    @GetMapping("/answer/{id}")
    public AppResult<AnswerDetailView> answerDetail(
            @RequestHeader("Authorization") String credential,
            @PathVariable("id") String answerId) {
        return teacherAppService.answerDetail(credential, answerId);
    }

    @GetMapping("/answers")
    public AppResult<PageResult<TeacherAnswerItem>> answers(
            @RequestHeader("Authorization") String credential,
            @RequestParam(value = "classId", required = false) String classId,
            @RequestParam(value = "exerciseId", required = false) String exerciseId,
            @RequestParam(value = "studentId", required = false) String studentId,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        return teacherAppService.answers(credential, classId, exerciseId, studentId, status, page, size);
    }
}
