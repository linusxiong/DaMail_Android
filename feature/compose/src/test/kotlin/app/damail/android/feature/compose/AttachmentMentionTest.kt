package app.damail.android.feature.compose

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** On Robolectric only so that the phrases are also compiled where the app's other tests run; no Android API is used. */
@RunWith(RobolectricTestRunner::class)
class AttachmentMentionTest {
    private fun check(expected: Boolean, vararg texts: String) =
        assertEquals(emptyList<String>(), texts.filter { AttachmentMention.isIn(it) != expected })

    @Test
    fun `a file handed over in Chinese is noticed`() = check(
        true,
        "合同见附件",
        "详见附件。",
        "请查收附件，谢谢",
        "您好：\n请您查看附件",
        "麻烦看一下附件",
        "附件请查收",
        "附件是这个月的报表",
        "你好，附件为最新版本",
        "随信附上报价单",
        "已附上简历",
        "附上发票，请查收",
        "报价单在附件里。",
        "资料都在附件中，有问题再联系",
    )

    @Test
    fun `a file handed over in English is noticed`() = check(
        true,
        "The invoice is attached.",
        "Both files are attached to this email",
        "Please find attached the report",
        "Please see the attached file",
        "See attached",
        "Please review the attachment and let me know",
        "I've attached the slides",
        "I’ve attached the slides",
        "I attached the slides",
        "We have enclosed the contract",
        "I'm attaching the photos",
        "Hi Ann,\n\nAttached is the plan.",
        "PLEASE FIND ATTACHED",
    )

    @Test
    fun `talking about attachments is not handing one over`() = check(
        false,
        "",
        "你的附件打不开",
        "我没看见附件",
        "没见附件",
        "附件呢？",
        "你发的附件是空的",
        "附件是不是漏了？",
        "附件是空的",
        "合同在附件里吗？",
        "不在附件里。",
        "附上链接：example.com",
        "随信附上我的电话",
        "不需要附件",
        "Your attachment did not open",
        "I can't find the attachment",
        "I don't see attached files here",
        "Did you see the attached invoice?",
        "The file isn't attached",
        "I am attached to this idea",
        "The sensor is attached to the wall",
        "No attachments please",
        "Can you send it without an attachment",
    )

    @Test
    fun `quoted lines are somebody else's words`() = check(
        false,
        "收到，谢谢\n> 合同见附件",
        "Thanks!\n> Please find attached the report\n > I've attached the slides",
    )
}
