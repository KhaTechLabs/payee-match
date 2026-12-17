package com.khatechlabs.payeematch.protocol.eu.eds;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

/**
 * Reads an EDS file in XML (root element {@code schemeParticipants}). Document type declarations
 * and external entities are refused, so a file cannot make the parser read a file or open a
 * connection. Elements the schema does not define are ignored.
 *
 * @author Navjyot Joshi
 */
final class EdsXmlReader {

  private EdsXmlReader() {}

  static EdsRaw.File read(InputStream in) {
    Document doc = parse(in);
    Element root = doc.getDocumentElement();
    if (!"schemeParticipants".equals(root.getTagName())) {
      throw new EdsFormatException("Not an EDS file: the root element is not schemeParticipants");
    }
    EdsRaw.Header header =
        new EdsRaw.Header(
            attr(root, "product"),
            attr(root, "fileType"),
            attr(root, "fileDate"),
            attr(root, "effectiveDateTime"));
    List<EdsRaw.Participant> participants = new ArrayList<>();
    for (Element e : children(root, "schemeParticipant")) {
      participants.add(participant(e));
    }
    return new EdsRaw.File(header, participants);
  }

  private static EdsRaw.Participant participant(Element e) {
    EdsRaw.Participant p = new EdsRaw.Participant();
    p.bic = text(e, "participantBic");
    p.name = text(e, "participantName");
    p.countryCode = text(e, "countryCode");
    for (Element nans : children(e, "nans")) {
      for (Element nan : children(nans, "nan")) {
        p.nans.add(nan.getTextContent());
      }
    }
    for (Element contacts : children(e, "operationalContacts")) {
      for (Element c : children(contacts, "operationalContact")) {
        p.operationalContacts.add(text(c, "email"));
      }
    }
    for (Element scheme : children(e, "scheme")) {
      p.schemeCodes.add(text(scheme, "code"));
      for (Element uris : children(scheme, "uris")) {
        for (Element u : children(uris, "uri")) {
          p.uris.add(uri(u));
        }
      }
      for (Element roles : children(scheme, "roles")) {
        for (Element r : children(roles, "role")) {
          p.roles.add(text(r, "code"));
        }
      }
      for (Element options : children(scheme, "options")) {
        for (Element o : children(options, "option")) {
          p.options.add(
              new EdsRaw.Option(text(o, "code"), text(o, "readinessDate"), text(o, "leavingDate")));
        }
      }
      p.readinessDate = text(scheme, "readinessDate");
      p.leavingDate = text(scheme, "leavingDate");
    }
    return p;
  }

  private static EdsRaw.Uri uri(Element u) {
    List<String> bics = new ArrayList<>();
    for (Element holders : children(u, "accountHoldingBics")) {
      for (Element b : children(holders, "accountHoldingBic")) {
        bics.add(b.getTextContent());
      }
    }
    return new EdsRaw.Uri(
        text(u, "environment"),
        text(u, "operation"),
        text(u, "apiUri"),
        text(u, "apiVersion"),
        text(u, "priorityNumber"),
        bics,
        text(u, "startDateTime"),
        text(u, "endDateTime"),
        text(u, "note"));
  }

  private static Document parse(InputStream in) {
    try {
      DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
      f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      f.setFeature("http://xml.org/sax/features/external-general-entities", false);
      f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      f.setXIncludeAware(false);
      f.setExpandEntityReferences(false);
      DocumentBuilder b = f.newDocumentBuilder();
      b.setErrorHandler(null);
      return b.parse(in);
    } catch (ParserConfigurationException e) {
      throw new IllegalStateException("No safe XML parser available", e);
    } catch (SAXException e) {
      throw new EdsFormatException("The file is not well-formed XML (or has a DOCTYPE)");
    } catch (IOException e) {
      throw new EdsFormatException("The file could not be read", e);
    }
  }

  private static String attr(Element e, String name) {
    return e.hasAttribute(name) ? e.getAttribute(name) : null;
  }

  private static List<Element> children(Element parent, String name) {
    List<Element> out = new ArrayList<>();
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element child && name.equals(child.getTagName())) {
        out.add(child);
      }
    }
    return out;
  }

  private static String text(Element parent, String name) {
    List<Element> found = children(parent, name);
    if (found.isEmpty()) {
      return null;
    }
    return found.get(0).getTextContent();
  }
}
