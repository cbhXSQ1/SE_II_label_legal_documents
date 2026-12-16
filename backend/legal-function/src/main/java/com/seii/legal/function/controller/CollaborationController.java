package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.collab.ChatGroupView;
import com.seii.legal.function.dto.collab.ChatMessageView;
import com.seii.legal.function.dto.collab.DifficultQuestionCommand;
import com.seii.legal.function.dto.collab.DifficultQuestionView;
import com.seii.legal.function.service.CollaborationAppService;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/app/collab")
public class CollaborationController {

    private final CollaborationAppService collaborationAppService;

    public CollaborationController(CollaborationAppService collaborationAppService) {
        this.collaborationAppService = collaborationAppService;
    }

    @GetMapping("/difficult-questions")
    public AppResult<List<DifficultQuestionView>> difficultQuestions(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam(required = false) String documentId) {
        return collaborationAppService.difficultQuestions(credential, taskId, documentId);
    }

    @PostMapping("/difficult-questions")
    public AppResult<DifficultQuestionView> createDifficultQuestion(
            @RequestHeader("Authorization") String credential,
            @RequestBody DifficultQuestionCommand command) {
        return collaborationAppService.createDifficultQuestion(credential, command);
    }

    @PutMapping("/difficult-questions/{questionId}")
    public AppResult<DifficultQuestionView> updateDifficultQuestion(
            @RequestHeader("Authorization") String credential,
            @PathVariable String questionId,
            @RequestBody DifficultQuestionCommand command) {
        return collaborationAppService.updateDifficultQuestion(credential, questionId, command);
    }

    @DeleteMapping("/difficult-questions/{questionId}")
    public AppResult<Void> deleteDifficultQuestion(
            @RequestHeader("Authorization") String credential,
            @PathVariable String questionId) {
        return collaborationAppService.deleteDifficultQuestion(credential, questionId);
    }

    @GetMapping("/chat/groups")
    public AppResult<List<ChatGroupView>> chatGroups(
            @RequestHeader("Authorization") String credential) {
        return collaborationAppService.chatGroups(credential);
    }

    @GetMapping("/chat/messages")
    public AppResult<List<ChatMessageView>> chatMessages(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId) {
        return collaborationAppService.chatMessages(credential, taskId);
    }

    @PostMapping("/chat/messages")
    public AppResult<ChatMessageView> sendChatMessage(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam(required = false) String content,
            @RequestParam(required = false) String quoteJson,
            @RequestParam(value = "files", required = false) List<MultipartFile> files) {
        return collaborationAppService.sendChatMessage(credential, taskId, content, quoteJson, files);
    }

    @GetMapping("/chat/attachments/{attachmentId}")
    public ResponseEntity<byte[]> chatAttachment(
            @RequestHeader("Authorization") String credential,
            @PathVariable String attachmentId) {
        CollaborationAppService.AttachmentData data =
                collaborationAppService.chatAttachment(credential, attachmentId);
        if (data == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        MediaType type;
        try {
            type = MediaType.parseMediaType(data.contentType() == null
                    ? MediaType.APPLICATION_OCTET_STREAM_VALUE : data.contentType());
        } catch (RuntimeException failure) {
            type = MediaType.APPLICATION_OCTET_STREAM;
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(type);
        headers.setContentLength(data.data().length);
        headers.setContentDisposition(ContentDisposition.inline()
                .filename(data.fileName() == null ? "attachment" : data.fileName(),
                        java.nio.charset.StandardCharsets.UTF_8).build());
        return new ResponseEntity<>(data.data(), headers, HttpStatus.OK);
    }
}
