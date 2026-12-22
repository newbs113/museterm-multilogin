import com.museterm.multilogin.ChatMerge;
import com.museterm.multilogin.Models;
import com.museterm.multilogin.PinLock;
import com.museterm.multilogin.TokenTextParser;

import java.util.ArrayList;
import java.util.List;

public class CoreLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean cond) {
        if (cond) {
            passed++;
            System.out.println("PASS " + name);
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) {
        // PinLock
        check("pin format valid", PinLock.isValidPinFormat("1234") && PinLock.isValidPinFormat("12345678"));
        check("pin format rejects short/alpha", !PinLock.isValidPinFormat("123") && !PinLock.isValidPinFormat("abcd"));
        PinLock.HashPair hp = PinLock.create("2580");
        check("pin verify correct", PinLock.verify("2580", hp.saltHex, hp.hashHex));
        check("pin verify wrong", !PinLock.verify("2581", hp.saltHex, hp.hashHex));
        PinLock.HashPair hp2 = PinLock.create("2580");
        check("pin uses random salt", !hp.saltHex.equals(hp2.saltHex) && !hp.hashHex.equals(hp2.hashHex));

        // TokenTextParser
        TokenTextParser.Result r1 = TokenTextParser.parse(
                "Paket Power\n42% digunakan\nBatas mingguan diatur ulang tanggal 29 Des\nToken tambahan\n10% digunakan\n500rb token tersisa",
                null);
        check("token id parsed", r1 != null);
        check("token id plan", r1 != null && "Power".equals(r1.plan));
        check("token id pct", r1 != null && "42".equals(r1.pct));
        check("token id addPct", r1 != null && "10".equals(r1.addPct));
        check("token id addLeft", r1 != null && r1.addLeft.contains("500"));
        check("token empty rejected", TokenTextParser.parse("halo dunia", null) == null);

        // ChatMerge same-ms dedup + overlap window
        Models.ChatMessage m1 = new Models.ChatMessage();
        m1.id = "a1"; m1.createdAt = 5000L; m1.text = "hi";
        Models.ChatMessage m2 = new Models.ChatMessage();
        m2.id = "a2"; m2.createdAt = 5000L; m2.text = "same ms";
        Models.ChatMessage m3 = new Models.ChatMessage();
        m3.id = "a3"; m3.createdAt = 6000L; m3.text = "later";

        List<Models.ChatMessage> existing = new ArrayList<>();
        existing.add(m1);
        check("chat overlap since", ChatMerge.nextSince(existing) == 4000L);

        List<Models.ChatMessage> incoming = new ArrayList<>();
        incoming.add(m1); // duplicate
        incoming.add(m2); // same-ms new message
        incoming.add(m3); // newer
        List<Models.ChatMessage> merged = ChatMerge.merge(existing, incoming);
        check("chat merge dedups by id", merged.size() == 3);
        check("chat countNew excludes dup", ChatMerge.countNew(existing, incoming) == 2);
        check("chat sorted chronologically", merged.get(2).id.equals("a3"));

        // Process suffix slot check
        check("slot default color valid", Models.defaultColorForSlot(1).matches("^#[0-9A-F]{6}$"));
        check("status normalization", "Aktif".equals(Models.normalizeStatus("random")));
        check("kind normalization", "brief".equals(Models.normalizeKind("BRIEF")));

        System.out.println(passed + "/" + (passed + failed) + " PASS");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
