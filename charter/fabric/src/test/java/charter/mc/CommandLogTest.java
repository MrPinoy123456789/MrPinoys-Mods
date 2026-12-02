package charter.mc;

import charter.mc.moderation.CommandLog;

import static charter.mc.FabricSuite.check;

/** The line the command log writes, and what it hides from a private message. */
final class CommandLogTest {

    private CommandLogTest() {
    }

    static void run() {
        check("command log: root of a plain command", CommandLog.root("invsee Steve").equals("invsee"));
        check("command log: root drops the slash", CommandLog.root("/give Steve diamond").equals("give"));
        check("command log: root drops the namespace", CommandLog.root("/minecraft:gamemode creative").equals("gamemode"));
        check("command log: root is lower case", CommandLog.root("  InvRestore Steve").equals("invrestore"));
        check("command log: root of a bare word", CommandLog.root("spawn").equals("spawn"));

        check("command log: an ordinary command is shown whole", CommandLog.shown("spawn").equals("/spawn"));
        check("command log: one slash only", CommandLog.shown("/tp 0 64 0").equals("/tp 0 64 0"));
        check("command log: msg hides the text", CommandLog.shown("msg Bob meet at the gate").equals("/msg Bob <message hidden>"));
        check("command log: namespaced, upper case tell hides the text",
                CommandLog.shown("/Minecraft:TELL Bob hi").equals("/Minecraft:TELL Bob <message hidden>"));
        check("command log: whisper and w hide the text", CommandLog.shown("w Bob hi").equals("/w Bob <message hidden>")
                && CommandLog.shown("whisper Bob hi there").equals("/whisper Bob <message hidden>"));
        check("command log: reply hides the text", CommandLog.shown("r on my way").equals("/r <message hidden>")
                && CommandLog.shown("reply ok").equals("/reply <message hidden>"));
        check("command log: team message hides the text", CommandLog.shown("tm push left").equals("/tm <message hidden>")
                && CommandLog.shown("teammsg push left").equals("/teammsg <message hidden>"));
        check("command log: msg with no text shows the target", CommandLog.shown("msg Bob").equals("/msg Bob"));
        check("command log: a word that starts with msg is not hidden", CommandLog.shown("msgs Bob hi").equals("/msgs Bob hi"));

        String uuid = "00000000-0000-0000-0000-000000000001";
        check("command log: line", CommandLog.line("Steve", uuid, 1, 64, -3, "minecraft:overworld", "invsee Alex")
                .equals("[Command] Steve (" + uuid + ") at 1 64 -3 in minecraft:overworld: /invsee Alex"));
        check("command log: line hides a message", CommandLog.line("Steve", uuid, 0, 0, 0, "minecraft:the_nether", "/msg Bob hi")
                .equals("[Command] Steve (" + uuid + ") at 0 0 0 in minecraft:the_nether: /msg Bob <message hidden>"));
    }
}
