package dev.clem.visitorlogs;

import org.springframework.stereotype.Component;
import org.thymeleaf.context.ITemplateContext;
import org.thymeleaf.model.IModel;
import org.thymeleaf.model.IModelFactory;
import org.thymeleaf.processor.element.IElementModelStructureHandler;
import reactor.core.publisher.Mono;
import run.halo.app.theme.dialect.TemplateHeadProcessor;

@Component
public class VisitorHeadProcessor implements TemplateHeadProcessor {

    private static final String SCRIPT_TAG =
        "<script src=\"/visitor-logs/beacon.js?v=1.1.0\" defer></script>\n";

    @Override
    public Mono<Void> process(ITemplateContext context, IModel model,
                              IElementModelStructureHandler structureHandler) {
        IModelFactory factory = context.getModelFactory();
        model.add(factory.createText(SCRIPT_TAG));
        return Mono.empty();
    }
}
