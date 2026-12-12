package com.example.lightwell.probes;

import com.ctc.wstx.stax.WstxInputFactory;
import com.jayway.jsonpath.JsonPath;
import org.json.JSONObject;
import org.json.XML;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.SimpleEvaluationContext;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamReader;
import java.io.StringReader;
import java.util.List;

/** The probe catalogue. Payloads are small strings, processed locally. */
final class Probes {

    private static final int DEPTH = 20_000;

    private Probes() {
    }

    static List<Probe> all() {
        return List.of(
                probe("woodstox-core", "CVE-2022-40152",
                        "deeply nested DTD content model -> stack overflow",
                        Probes::woodstoxNestedDtd),
                probe("org.json", "CVE-2022-45688",
                        "XML.toJSONObject on deeply nested XML -> stack overflow",
                        Probes::orgJsonNestedXml),
                new FixSignatureProbe("org.json", "CVE-2023-5072",
                        "parser fix: object text cut off after ',' must fail with \"must end with '}'\"",
                        Probes::orgJsonTruncatedObject, "must end with '}'"),
                probe("json-path", "CVE-2023-51074",
                        "deeply nested filter expression -> stack overflow",
                        Probes::jsonPathNestedFilter),
                probe("spring-expression", "CVE-2023-20861",
                        "SpEL string repeat 'X' * 10,000,000 -> memory exhaustion",
                        Probes::spelRepeat),
                probe("spring-expression", "CVE-2023-20863",
                        "SpEL expression of 12,000 chars -> unbounded parse",
                        Probes::spelLongExpression));
    }

    // --- payloads -------------------------------------------------------

    private static void woodstoxNestedDtd() throws Exception {
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE r [<!ELEMENT r "
                + "(".repeat(DEPTH) + "a" + ")".repeat(DEPTH)
                + "><!ELEMENT a EMPTY>]><r/>";
        XMLInputFactory f = new WstxInputFactory();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, true);
        XMLStreamReader r = f.createXMLStreamReader(new StringReader(xml));
        while (r.hasNext()) {
            r.next();
        }
    }

    private static void orgJsonNestedXml() {
        XML.toJSONObject("<a>".repeat(DEPTH) + "x" + "</a>".repeat(DEPTH));
    }

    /**
     * The upstream fix (20231013) adds an end-of-input check after ',' to the
     * JSONObject parser. This is a fix-signature check, not a DoS trigger:
     * unfixed builds fail later with "Missing value", fixed builds fail at once
     * with "must end with '}'".
     */
    private static void orgJsonTruncatedObject() {
        new JSONObject("{\"a\":{\"b\":2,");
    }

    private static void jsonPathNestedFilter() {
        String path = "$[?(" + "(".repeat(DEPTH) + "@.a == 1" + ")".repeat(DEPTH) + ")]";
        JsonPath.read("[{\"a\":1}]", path);
    }

    private static void spelRepeat() {
        new SpelExpressionParser().parseExpression("'X' * 10000000")
                .getValue(SimpleEvaluationContext.forReadOnlyDataBinding().build());
    }

    private static void spelLongExpression() {
        new SpelExpressionParser().parseExpression("1" + "+1".repeat(6_000))
                .getValue(SimpleEvaluationContext.forReadOnlyDataBinding().build());
    }

    // --- helper ---------------------------------------------------------

    @FunctionalInterface
    private interface Attack {
        void run() throws Exception;
    }

    /** A probe whose vulnerable version also throws: only the fix's own message counts. */
    private record FixSignatureProbe(String library, String cve, String description, Attack payload,
                                     String marker) implements Probe {
        @Override
        public void attack() throws Exception {
            payload.run();
        }

        @Override
        public boolean rejectedByFix(Throwable t) {
            return t.getMessage() != null && t.getMessage().contains(marker);
        }
    }

    private static Probe probe(String library, String cve, String description, Attack attack) {
        return new Probe() {
            @Override
            public String library() {
                return library;
            }

            @Override
            public String cve() {
                return cve;
            }

            @Override
            public String description() {
                return description;
            }

            @Override
            public void attack() throws Exception {
                attack.run();
            }
        };
    }
}
