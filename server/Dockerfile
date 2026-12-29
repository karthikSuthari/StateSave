FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY build/install/server /app
RUN sed -i 's/\r$//' /app/bin/server && chmod +x /app/bin/server
ENV PORT=8080
EXPOSE 8080
CMD ["/app/bin/server"]
