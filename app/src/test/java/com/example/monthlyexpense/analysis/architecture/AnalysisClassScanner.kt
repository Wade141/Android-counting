package com.example.monthlyexpense.analysis.architecture

import java.io.File
import java.util.jar.JarFile
import org.objectweb.asm.*
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

internal data class AnalysisCall(val owner: String, val method: String, val bootstrap: Boolean = false)
internal data class InspectedAnalysisClass(val owner: String, val dependencies: Set<String>, val calls: Set<AnalysisCall>)

/** ClassRemapper traverses descriptors, generics, inheritance, annotations and bytecode instructions. */
internal object AnalysisClassScanner {
    fun scan(bytes: ByteArray, owner: String? = null): InspectedAnalysisClass {
        val reader = ClassReader(bytes)
        val dependencies = mutableSetOf<String>()
        val calls = mutableSetOf<AnalysisCall>()
        reader.accept(ClassRemapper(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitAnnotation(descriptor: String, visible: Boolean) = annotationValues()
            override fun visitTypeAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String, visible: Boolean) = annotationValues()
            override fun visitField(access: Int, name: String, descriptor: String, signature: String?, value: Any?) =
                object : FieldVisitor(Opcodes.ASM9) {
                    override fun visitAnnotation(descriptor: String, visible: Boolean) = annotationValues()
                    override fun visitTypeAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String, visible: Boolean) = annotationValues()
                }
            override fun visitRecordComponent(name: String, descriptor: String, signature: String?) =
                object : RecordComponentVisitor(Opcodes.ASM9) {
                    override fun visitAnnotation(descriptor: String, visible: Boolean) = annotationValues()
                    override fun visitTypeAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String, visible: Boolean) = annotationValues()
                }
            override fun visitMethod(access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?) =
                object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitAnnotation(descriptor: String, visible: Boolean) = annotationValues()
                    override fun visitAnnotationDefault() = annotationValues()
                    override fun visitParameterAnnotation(parameter: Int, descriptor: String, visible: Boolean) = annotationValues()
                    override fun visitTypeAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String, visible: Boolean) = annotationValues()
                    override fun visitInsnAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String, visible: Boolean) = annotationValues()
                    override fun visitTryCatchAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String, visible: Boolean) = annotationValues()
                    override fun visitLocalVariableAnnotation(typeRef: Int, typePath: TypePath?, start: Array<out Label>, end: Array<out Label>, index: IntArray, descriptor: String, visible: Boolean) = annotationValues()
                    override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                        calls += AnalysisCall(owner, name)
                    }
                    override fun visitInvokeDynamicInsn(name: String, descriptor: String, bootstrapMethodHandle: Handle, vararg bootstrapMethodArguments: Any) {
                        calls += AnalysisCall(bootstrapMethodHandle.owner, bootstrapMethodHandle.name, bootstrap = true)
                        bootstrapMethodArguments.filterIsInstance<Handle>().forEach {
                            calls += AnalysisCall(it.owner, it.name)
                        }
                    }
                }
        }, object : Remapper() {
            override fun map(internalName: String): String {
                dependencies += internalName
                return internalName
            }
        }), 0)
        dependencies -= reader.className
        return InspectedAnalysisClass(owner ?: reader.className, dependencies, calls)
    }

    private fun annotationValues(): AnnotationVisitor = object : AnnotationVisitor(Opcodes.ASM9) {
        override fun visitAnnotation(name: String?, descriptor: String) = annotationValues()
        override fun visitArray(name: String?) = annotationValues()
    }

    fun bytes(type: Class<*>): ByteArray = requireNotNull(type.getResourceAsStream("/${type.name.replace('.', '/')}.class"))
        .use { it.readBytes() }

    fun classesAt(type: Class<*>): Map<String, ByteArray> {
        val location = File(requireNotNull(type.protectionDomain?.codeSource).location.toURI())
        if (location.isDirectory) return location.walkTopDown().filter { it.isFile && it.extension == "class" }
            .associate { it.relativeTo(location).invariantSeparatorsPath.removeSuffix(".class") to it.readBytes() }
        return JarFile(location).use { jar ->
            jar.entries().asSequence().filter { it.name.endsWith(".class") }.associate { entry ->
                entry.name.removeSuffix(".class") to jar.getInputStream(entry).use { it.readBytes() }
            }
        }
    }
}
