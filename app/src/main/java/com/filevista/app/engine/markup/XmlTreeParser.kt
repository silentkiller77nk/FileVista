package com.filevista.app.engine.markup

import org.xml.sax.Attributes
import org.xml.sax.EntityResolver
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.XMLReader
import org.xml.sax.ext.LexicalHandler
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

data class XmlAttribute(
    val name: String,
    val value: String
)

data class XmlTreeNode(
    val id: String,
    val tagName: String,
    val attributes: List<XmlAttribute>,
    val textPreview: String?,
    val depth: Int,
    val xpath: String,
    val children: List<XmlTreeNode>
)

data class FlatXmlNode(
    val node: XmlTreeNode,
    val isExpanded: Boolean,
    val hasChildren: Boolean
)

data class XmlParseResult(
    val roots: List<XmlTreeNode>,
    val totalNodes: Int,
    val truncated: Boolean,
    val errorMessage: String? = null
)

/**
 * XXE-safe pure-Kotlin XML tree parser using hardened JDK SAX.
 * Enforces [MAX_DEPTH] and [MAX_NODES] guards and generates exact 1-based XPath expressions.
 */
object XmlTreeParser {
    const val MAX_DEPTH = 64
    const val MAX_NODES = 5_000
    private const val MAX_TEXT_PREVIEW_CHARS = 120

    private val FORBIDDEN_DECLARATIONS = listOf("<!DOCTYPE", "<!ENTITY")

    fun parse(source: String): XmlParseResult {
        val cleaned = source.removePrefix("\uFEFF")
        if (cleaned.isBlank()) {
            return XmlParseResult(emptyList(), 0, false, "XML document is empty.")
        }
        if (containsForbiddenDeclaration(cleaned)) {
            return XmlParseResult(
                roots = emptyList(),
                totalNodes = 0,
                truncated = false,
                errorMessage = "XML contains disallowed DOCTYPE or ENTITY declarations."
            )
        }

        val reader = try {
            createSecureReader()
        } catch (error: Exception) {
            return XmlParseResult(
                emptyList(),
                0,
                false,
                "Unable to initialize secure XML parser."
            )
        }

        val rootBuilders = mutableListOf<MutableNode>()
        val stack = ArrayDeque<MutableNode>()
        var totalNodes = 0
        var truncated = false
        var depthExceeded = false

        reader.contentHandler = object : DefaultHandler() {
            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes
            ) {
                if (truncated) return
                val depth = stack.size
                if (depth >= MAX_DEPTH) {
                    depthExceeded = true
                    truncated = true
                    return
                }
                if (totalNodes >= MAX_NODES) {
                    truncated = true
                    return
                }
                totalNodes++
                val tag = qName?.takeIf { it.isNotBlank() }
                    ?: localName?.takeIf { it.isNotBlank() }
                    ?: "element"
                val attrList = ArrayList<XmlAttribute>(attributes.length)
                for (i in 0 until attributes.length) {
                    val attrName = attributes.getQName(i)?.takeIf { it.isNotBlank() }
                        ?: attributes.getLocalName(i).orEmpty()
                    if (attrName.isNotEmpty()) {
                        attrList.add(XmlAttribute(attrName, attributes.getValue(i).orEmpty()))
                    }
                }
                val builder = MutableNode(
                    tagName = tag,
                    attributes = attrList,
                    depth = depth
                )
                if (stack.isEmpty()) {
                    rootBuilders.add(builder)
                } else {
                    stack.last().children.add(builder)
                }
                stack.addLast(builder)
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (truncated || stack.isEmpty() || length <= 0) return
                val current = stack.last()
                if (current.textBuffer.length < MAX_TEXT_PREVIEW_CHARS + 16) {
                    current.textBuffer.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                if (stack.isNotEmpty()) {
                    val expectedTag = qName?.takeIf { it.isNotBlank() }
                        ?: localName?.takeIf { it.isNotBlank() }
                    if (!truncated || stack.last().tagName == expectedTag) {
                        stack.removeLast()
                    }
                }
            }
        }

        return try {
            reader.parse(InputSource(StringReader(cleaned)))
            val frozenRoots = freezeList(rootBuilders, parentPath = "")
            XmlParseResult(
                roots = frozenRoots,
                totalNodes = totalNodes,
                truncated = truncated,
                errorMessage = when {
                    frozenRoots.isEmpty() -> "No XML elements found."
                    depthExceeded -> "XML nesting exceeded maximum depth of $MAX_DEPTH (tree truncated)."
                    else -> null
                }
            )
        } catch (error: SAXException) {
            val partialRoots = if (rootBuilders.isNotEmpty()) freezeList(rootBuilders, "") else emptyList()
            XmlParseResult(
                roots = partialRoots,
                totalNodes = totalNodes,
                truncated = truncated,
                errorMessage = error.message?.takeIf { it.isNotBlank() } ?: "Malformed XML document."
            )
        } catch (error: Exception) {
            XmlParseResult(
                roots = emptyList(),
                totalNodes = 0,
                truncated = false,
                errorMessage = "Malformed XML document."
            )
        }
    }

    /**
     * Iterative DFS producing visible rows for [expandedIds].
     */
    fun flattenVisible(
        roots: List<XmlTreeNode>,
        expandedIds: Set<String>
    ): List<FlatXmlNode> {
        val result = ArrayList<FlatXmlNode>()
        val stack = ArrayDeque<XmlTreeNode>()
        for (i in roots.lastIndex downTo 0) {
            stack.addLast(roots[i])
        }
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            val hasChildren = node.children.isNotEmpty()
            val isExpanded = hasChildren && node.id in expandedIds
            result.add(FlatXmlNode(node = node, isExpanded = isExpanded, hasChildren = hasChildren))
            if (isExpanded) {
                for (i in node.children.lastIndex downTo 0) {
                    stack.addLast(node.children[i])
                }
            }
        }
        return result
    }

    fun collectAllExpandableIds(roots: List<XmlTreeNode>): Set<String> {
        val ids = LinkedHashSet<String>()
        val stack = ArrayDeque<XmlTreeNode>()
        roots.forEach { stack.addLast(it) }
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            if (node.children.isNotEmpty()) {
                ids.add(node.id)
                node.children.forEach { stack.addLast(it) }
            }
        }
        return ids
    }

    private fun freezeList(nodes: List<MutableNode>, parentPath: String): List<XmlTreeNode> {
        val totalByTag = mutableMapOf<String, Int>()
        nodes.forEach { totalByTag[it.tagName] = (totalByTag[it.tagName] ?: 0) + 1 }

        val seenByTag = mutableMapOf<String, Int>()
        return nodes.map { node ->
            val index = (seenByTag[node.tagName] ?: 0) + 1
            seenByTag[node.tagName] = index
            val duplicate = (totalByTag[node.tagName] ?: 0) > 1
            val segment = if (duplicate) "${node.tagName}[$index]" else node.tagName
            val xpath = "$parentPath/$segment"
            val trimmedText = node.textBuffer.toString().trim().replace(Regex("\\s+"), " ")
                .takeIf { it.isNotEmpty() }
                ?.let { raw ->
                    if (raw.length <= MAX_TEXT_PREVIEW_CHARS) raw
                    else raw.take(MAX_TEXT_PREVIEW_CHARS - 1) + "…"
                }
            val frozenChildren = freezeList(node.children, xpath)
            XmlTreeNode(
                id = xpath,
                tagName = node.tagName,
                attributes = node.attributes,
                textPreview = trimmedText,
                depth = node.depth,
                xpath = xpath,
                children = frozenChildren
            )
        }
    }

    private fun containsForbiddenDeclaration(source: String): Boolean {
        return FORBIDDEN_DECLARATIONS.any { token ->
            source.indexOf(token, ignoreCase = true) >= 0
        }
    }

    private fun createSecureReader(): XMLReader {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = true
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        trySetOptionalFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true)
        trySetOptionalFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
        trySetOptionalFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false)

        val reader = factory.newSAXParser().xmlReader
        reader.setFeature("http://xml.org/sax/features/external-general-entities", false)
        reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        reader.entityResolver = EntityResolver { _, _ ->
            throw SAXException("External entities are not permitted.")
        }
        try {
            reader.setProperty(
                "http://xml.org/sax/properties/lexical-handler",
                object : LexicalHandler {
                    override fun startDTD(name: String?, publicId: String?, systemId: String?) {
                        throw SAXException("DOCTYPE declarations are not permitted.")
                    }
                    override fun endDTD() = Unit
                    override fun startEntity(name: String?) = Unit
                    override fun endEntity(name: String?) = Unit
                    override fun startCDATA() = Unit
                    override fun endCDATA() = Unit
                    override fun comment(ch: CharArray?, start: Int, length: Int) = Unit
                }
            )
        } catch (_: Exception) {
            // Optional lexical handler unsupported on this SAX implementation.
        }
        return reader
    }

    private fun trySetOptionalFeature(factory: SAXParserFactory, name: String, value: Boolean) {
        try {
            factory.setFeature(name, value)
        } catch (_: Exception) {
            // Optional feature unsupported on Android Expat.
        }
    }

    private class MutableNode(
        val tagName: String,
        val attributes: List<XmlAttribute>,
        val depth: Int
    ) {
        val children = mutableListOf<MutableNode>()
        val textBuffer = StringBuilder()
    }
}
