package io.github.drawerdev.aichat.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import io.github.drawerdev.aichat.model.Attachment;
import io.github.drawerdev.aichat.model.ChatMessage;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class InterruptedReplyTest {

    @After
    public void reset() {
        I18n.setLanguageMode(I18n.LANG_AUTO);
    }

    @Test
    public void markFindStripEnglish() {
        I18n.setLanguageMode(I18n.LANG_EN);
        String marked = InterruptedReply.mark("Hello", "boom");
        assertEquals("Hello\n\n[Interrupted: boom]", marked);
        assertTrue(InterruptedReply.isInterrupted(marked));
        assertEquals("Hello", InterruptedReply.strip(marked));
    }

    @Test
    public void markFindStripJapanese() {
        I18n.setLanguageMode(I18n.LANG_JA);
        String marked = InterruptedReply.mark("こんにちは", "切れた");
        assertEquals("こんにちは\n\n[中断: 切れた]", marked);
        assertTrue(InterruptedReply.isInterrupted(marked));
        assertEquals("こんにちは", InterruptedReply.strip(marked));
    }

    @Test
    public void bothLanguagesAreSeenWhateverIsShownNow() {
        I18n.setLanguageMode(I18n.LANG_EN);
        assertTrue(InterruptedReply.isInterrupted("a\n\n[中断: x]"));
        assertEquals("a", InterruptedReply.strip("a\n\n[中断: x]"));
        I18n.setLanguageMode(I18n.LANG_JA);
        assertTrue(InterruptedReply.isInterrupted("a\n\n[Interrupted: x]"));
        assertEquals("a", InterruptedReply.strip("a\n\n[Interrupted: x]"));
    }

    @Test
    public void noMark() {
        assertFalse(InterruptedReply.isInterrupted("plain text"));
        assertEquals("plain text", InterruptedReply.strip("plain text"));
        assertFalse(InterruptedReply.isInterrupted(""));
        assertEquals("", InterruptedReply.strip(""));
    }

    @Test
    public void similarTextInTheMiddleIsNotAMark() {
        String text = "see\n\n[Interrupted: x]\n\nmore text";
        assertFalse(InterruptedReply.isInterrupted(text));
        assertEquals(text, InterruptedReply.strip(text));
        String listLike = "items [1] and [2]";
        assertFalse(InterruptedReply.isInterrupted(listLike));
        assertEquals(listLike, InterruptedReply.strip(listLike));
        // Looks like the start of a mark but is not at the end.
        assertFalse(InterruptedReply.isInterrupted("a\n\n[中断: x] tail"));
    }

    @Test
    public void closingBracketInsideTheMessage() {
        String marked = "body\n\n[Interrupted: HTTP 400: bad [param] value]";
        assertTrue(InterruptedReply.isInterrupted(marked));
        assertEquals("body", InterruptedReply.strip(marked));
    }

    @Test
    public void nullIsSafe() {
        assertFalse(InterruptedReply.isInterrupted(null));
        assertEquals("", InterruptedReply.strip(null));
        I18n.setLanguageMode(I18n.LANG_EN);
        assertEquals("\n\n[Interrupted: x]", InterruptedReply.mark(null, "x"));
    }

    @Test
    public void markedTwiceStripsOnlyTheLast() {
        String twice = "a\n\n[Interrupted: one]\n\n[Interrupted: two]";
        assertTrue(InterruptedReply.isInterrupted(twice));
        assertEquals("a\n\n[Interrupted: one]", InterruptedReply.strip(twice));
    }

    private static ChatMessage msg(String role, String content) {
        return new ChatMessage(1L, role, content, "m", 100L);
    }

    @Test
    public void historyStripsEveryReplyAndSkipsErrors() {
        List<ChatMessage> list = new ArrayList<ChatMessage>();
        list.add(msg(ChatMessage.ROLE_USER, "q1"));
        list.add(msg(ChatMessage.ROLE_ASSISTANT, "a1\n\n[Interrupted: x]"));
        ChatMessage err = msg(ChatMessage.ROLE_ASSISTANT, "HTTP 401: nope");
        err.isError = true;
        list.add(err);
        list.add(msg(ChatMessage.ROLE_USER, "q2 [Interrupted: not a mark]"));
        list.add(msg(ChatMessage.ROLE_ASSISTANT, "placeholder"));

        List<ChatMessage> out = InterruptedReply.historyForApi(list, list.size() - 1);
        assertEquals(3, out.size());
        assertEquals("q1", out.get(0).content);
        assertEquals("a1", out.get(1).content);
        assertEquals("q2 [Interrupted: not a mark]", out.get(2).content);
        // The originals are untouched.
        assertEquals("a1\n\n[Interrupted: x]", list.get(1).content);
    }

    @Test
    public void continuationHistoryEndsWithPartialReplyThenInstruction() {
        List<ChatMessage> list = new ArrayList<ChatMessage>();
        list.add(msg(ChatMessage.ROLE_USER, "q1"));
        ChatMessage earlier = msg(ChatMessage.ROLE_ASSISTANT, "a1\n\n[中断: old]");
        list.add(earlier);
        list.add(msg(ChatMessage.ROLE_USER, "q2"));
        ChatMessage target = msg(ChatMessage.ROLE_ASSISTANT, "partial\n\n[Interrupted: 503]");
        target.id = 7L;
        list.add(target);

        List<ChatMessage> out = InterruptedReply.continuationHistory(list, 3);
        assertEquals(5, out.size());
        assertEquals("a1", out.get(1).content);
        ChatMessage partial = out.get(out.size() - 2);
        ChatMessage instruction = out.get(out.size() - 1);
        assertEquals(ChatMessage.ROLE_ASSISTANT, partial.role);
        assertEquals("partial", partial.content);
        assertEquals(ChatMessage.ROLE_USER, instruction.role);
        assertEquals(InterruptedReply.CONTINUE_INSTRUCTION, instruction.content);
        assertTrue(instruction.content.startsWith("Your previous reply was cut off"));
        // The saved message is not changed and is not the sent object.
        assertEquals("partial\n\n[Interrupted: 503]", target.content);
        assertEquals("a1\n\n[中断: old]", earlier.content);
        assertFalse(partial == target);
    }

    @Test
    public void attachmentsAreKeptInCopies() {
        Attachment att = new Attachment(Attachment.TYPE_TEXT, "n.txt", "text/plain", null, "body", 4L);
        ChatMessage user = msg(ChatMessage.ROLE_USER, "see file");
        user.attachments.add(att);
        List<ChatMessage> list = new ArrayList<ChatMessage>();
        list.add(user);
        list.add(msg(ChatMessage.ROLE_ASSISTANT, "cut\n\n[Interrupted: x]"));

        List<ChatMessage> out = InterruptedReply.continuationHistory(list, 1);
        assertEquals(1, out.get(0).attachments.size());
        assertSame(att, out.get(0).attachments.get(0));
        assertFalse(out.get(0) == user);
        assertEquals(1, user.attachments.size());
    }
}
