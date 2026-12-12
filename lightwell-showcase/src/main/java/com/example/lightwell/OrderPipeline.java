package com.example.lightwell;

import com.ctc.wstx.stax.WstxInputFactory;
import com.jayway.jsonpath.JsonPath;
import org.json.JSONObject;
import org.json.XML;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.SimpleEvaluationContext;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.io.InputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Everyday use of the curated libraries. The output is the same in all three
 * flavors: switching to Lightwell needs no code change.
 *
 * XML (Woodstox StAX) -> JSON (org.json) -> query (json-path) -> pricing rule (SpEL)
 */
final class OrderPipeline {

    /** Business rule kept as data, as a rules engine would. */
    private static final String DISCOUNT_RULE =
            "#tier == 'gold' and #total > 100 ? #total * 0.90 : (#total > 100 ? #total * 0.95 : #total)";

    private OrderPipeline() {
    }

    static void run() throws Exception {
        System.out.println();
        System.out.println("--- Demo: order pipeline (same code, same result in every flavor) ---");

        String xml;
        try (InputStream in = OrderPipeline.class.getResourceAsStream("/orders.xml")) {
            xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        // 1. Woodstox: stream-parse and validate the input is well formed
        XMLInputFactory factory = new WstxInputFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        XMLStreamReader reader = factory.createXMLStreamReader(new StringReader(xml));
        int orders = 0;
        while (reader.hasNext()) {
            if (reader.next() == XMLStreamConstants.START_ELEMENT && "order".equals(reader.getLocalName())) {
                orders++;
            }
        }
        reader.close();
        System.out.println("1. Woodstox   parsed " + orders + " orders (" + factory.getClass().getSimpleName() + ")");

        // 2. org.json: XML -> JSON
        JSONObject json = XML.toJSONObject(xml);
        String jsonText = json.toString();
        System.out.println("2. org.json   converted to JSON, " + jsonText.length() + " chars");

        // 3. json-path: query the JSON
        List<String> bigOrders = JsonPath.read(jsonText, "$.orders.order[?(@.total > 100)].id");
        System.out.println("3. json-path  orders over 100: " + bigOrders);

        // 4. SpEL: apply the pricing rule, in a restricted (no type access) context
        Expression rule = new SpelExpressionParser().parseExpression(DISCOUNT_RULE);
        List<Map<String, Object>> all = JsonPath.read(jsonText, "$.orders.order[*]");
        System.out.println("4. SpEL       rule: " + DISCOUNT_RULE);
        for (Map<String, Object> order : all) {
            SimpleEvaluationContext ctx = SimpleEvaluationContext.forReadOnlyDataBinding().build();
            ctx.setVariable("tier", order.get("tier"));
            ctx.setVariable("total", new BigDecimal(order.get("total").toString()).doubleValue());
            Double price = rule.getValue(ctx, Double.class);
            System.out.printf(Locale.ROOT, "   %-7s %-10s %-7s %9.2f -> %9.2f%n",
                    order.get("id"), order.get("customer"), order.get("tier"),
                    ((Number) ctx.lookupVariable("total")).doubleValue(), price);
        }
    }
}
