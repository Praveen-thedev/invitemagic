package com.invitemagic.cinematic;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** A deliberately small subset for bundled, static scene artwork. */
final class TrustedCinematicSvg {
    static final String NS = "http://www.w3.org/2000/svg";
    static final String VIEW_BOX = "0 0 1080 1920";
    private static final Set<String> ELEMENTS = Set.of("svg","g","defs","linearGradient","radialGradient",
            "stop","path","rect","circle","ellipse","line","polygon","polyline");
    private static final Set<String> ATTRIBUTES = Set.of("viewBox","width","height","x","y","x1","x2","y1","y2",
            "cx","cy","r","rx","ry","fx","fy","d","points","transform","fill","fill-opacity","fill-rule",
            "stroke","stroke-width","stroke-opacity","stroke-linecap","stroke-linejoin","opacity","id",
            "offset","stop-color","stop-opacity","gradientUnits","gradientTransform");
    private static final Pattern ID = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,39}");
    private static final Pattern LOCAL_PAINT = Pattern.compile("url\\(#([A-Za-z][A-Za-z0-9_-]{0,39})\\)");
    private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{3}(?:[0-9A-Fa-f]{3})?|none");

    private TrustedCinematicSvg() {}

    static Document parse(byte[] source) {
        try {
            var factory = DocumentBuilderFactory.newDefaultNSInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setAttribute("jdk.xml.maxElementDepth", 48);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var parser = factory.newDocumentBuilder();
            parser.setErrorHandler(new DefaultHandler() {
                @Override public void error(org.xml.sax.SAXParseException e) throws SAXException { throw e; }
                @Override public void fatalError(org.xml.sax.SAXParseException e) throws SAXException { throw e; }
            });
            return parser.parse(new ByteArrayInputStream(source));
        } catch (IOException | SAXException | ParserConfigurationException e) {
            throw new IllegalArgumentException("unsafe or malformed artwork");
        }
    }

    static void validate(byte[] source) {
        var document = parse(source);
        var root = document.getDocumentElement();
        check("svg".equals(root.getLocalName()) && VIEW_BOX.equals(root.getAttribute("viewBox")), "invalid SVG viewBox");
        var gradients = new HashSet<String>();
        var references = new HashSet<String>();
        validateNode(document, gradients, references);
        check(gradients.containsAll(references), "unknown local paint");
    }

    private static void validateNode(Node node, Set<String> gradients, Set<String> references) {
        switch (node.getNodeType()) {
            case Node.DOCUMENT_NODE, Node.COMMENT_NODE -> { }
            case Node.TEXT_NODE -> check(node.getNodeValue().isBlank(), "unexpected artwork text");
            case Node.ELEMENT_NODE -> validateElement((Element) node, gradients, references);
            default -> throw new IllegalArgumentException("unsupported SVG node");
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            validateNode(child, gradients, references);
        }
    }

    private static void validateElement(Element element, Set<String> gradients, Set<String> references) {
        check(NS.equals(element.getNamespaceURI()) && ELEMENTS.contains(element.getLocalName()), "unsupported SVG element");
        var attrs = element.getAttributes();
        for (int index = 0; index < attrs.getLength(); index++) {
            var attribute = attrs.item(index);
            String name = attribute.getNodeName();
            String value = attribute.getNodeValue();
            if ("xmlns".equals(name) && "svg".equals(element.getLocalName()) && NS.equals(value)) continue;
            check(attribute.getNamespaceURI() == null && ATTRIBUTES.contains(name), "unsupported SVG attribute");
            switch (name) {
                case "fill", "stroke", "stop-color" -> {
                    var reference = LOCAL_PAINT.matcher(value);
                    if (reference.matches()) references.add(reference.group(1));
                    else check(COLOR.matcher(value).matches(), "unsafe SVG paint");
                }
                case "id" -> check(element.getLocalName().endsWith("Gradient") && ID.matcher(value).matches()
                        && gradients.add(value), "invalid or duplicate SVG ID");
                case "fill-rule" -> check(Set.of("nonzero","evenodd").contains(value), "invalid SVG fill rule");
                case "stroke-linecap" -> check(Set.of("butt","round","square").contains(value), "invalid SVG line cap");
                case "stroke-linejoin" -> check(Set.of("miter","round","bevel").contains(value), "invalid SVG line join");
                case "gradientUnits" -> check(Set.of("userSpaceOnUse","objectBoundingBox").contains(value), "invalid gradient units");
                case "transform", "gradientTransform" -> check(value.matches("[a-zA-Z0-9.(), +\\-]+"), "invalid SVG transform");
                case "d" -> check(value.matches("[MmZzLlHhVvCcSsQqTtAaEe0-9., +\\-\\s]+"), "invalid SVG path");
                default -> check(value.matches("[0-9.,%Ee +\\-\\s]+"), "invalid SVG geometry");
            }
        }
    }

    static void check(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
}
