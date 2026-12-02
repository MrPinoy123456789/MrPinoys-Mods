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
        check("command log: a typed double slash is kept", CommandLog.shown("/spawn").equals("//spawn"));
        check("command log: spacing is kept as typed", CommandLog.shown("say a   b").equals("/say a   b"));
        check("command log: msg hides the text", CommandLog.shown("msg Bob meet at the gate").equals("/msg Bob <message hidden>"));
        check("command log: namespaced, upper case tell hides the text",
                CommandLog.shown("Minecraft:TELL Bob hi").equals("/Minecraft:TELL Bob <message hidden>"));
        check("command log: a selector target is kept whole", CommandLog.shown("msg @a[name=Bob, limit=1] secret plan")
                .equals("/msg @a[name=Bob, limit=1] <message hidden>"));
        check("command log: msg through execute hides the text", CommandLog.shown("execute as @s run msg Bob secret")
                .equals("/execute as @s run msg Bob <message hidden>"));
        check("command log: nested execute reply hides the text", CommandLog.shown("execute at @s run execute as @s run r secret")
                .equals("/execute at @s run execute as @s run r <message hidden>"));
        check("command log: an unclosed bracket target still hides the text", CommandLog.shown("msg [secret plan")
                .equals("/msg [secret <message hidden>") && CommandLog.shown("msg @a[secret plan").equals("/msg @a[secret <message hidden>"));
        check("command log: run as an argument is not a command", CommandLog.shown("scoreboard players set run r 5")
                .equals("/scoreboard players set run r 5"));
        check("command log: execute run of an ordinary command is shown whole", CommandLog.shown("execute as @s run say r hi")
                .equals("/execute as @s run say r hi"));
        check("command log: a score holder named run does not hide a later message", CommandLog.shown(
                "execute if score run obj matches 1 run msg Bob secret").equals("/execute if score run obj matches 1 run msg Bob <message hidden>"));
        check("command log: return run msg hides the text", CommandLog.shown("return run msg Bob secret")
                .equals("/return run msg Bob <message hidden>"));
        check("command log: msg as an argument is not hidden", CommandLog.shown("say msg Bob hi").equals("/say msg Bob hi"));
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
        check("command log: line hides a message", CommandLog.line("Steve", uuid, 0, 0, 0, "minecraft:the_nether", "msg Bob hi")
                .equals("[Command] Steve (" + uuid + ") at 0 0 0 in minecraft:the_nether: /msg Bob <message hidden>"));
    }
}
