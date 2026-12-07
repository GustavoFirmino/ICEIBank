#!/bin/sh
# Aluno: Gustavo Pessoa Firmino Duarte
# Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
# Projeto: ICEIBank - Sprint 4 - Parte F
# OFFSET pessoal (2 ultimos digitos da matricula): 47
#
# Cria, dentro do LocalStack, os recursos "AWS" do ICEIBank. O LocalStack nao guarda estado entre
# reinicios: rode uma vez a cada vez que ele subir:
#   docker compose exec localstack sh /scripts/init.sh
set -e
CONTA=000000000000
REGIAO=us-east-1
PAPEL=arn:aws:iam::$CONTA:role/lambda-role
JAR=fileb:///serverless/comprovantes.jar
PACOTE=br.pucminas.labdamd.iceibank.serverless

echo "Fila SQS, topico SNS e a inscricao entre eles..."
# a fila vem ANTES do topico e a inscricao logo depois: um topico sem assinantes aceita a mensagem e a descarta,
# entao a janela entre criar o topico e inscrever a fila precisa ser a menor possivel
awslocal sqs create-queue --queue-name comprovantes
awslocal sns create-topic --name iceibank-transferencias-concluidas
awslocal sns subscribe \
  --topic-arn arn:aws:sns:$REGIAO:$CONTA:iceibank-transferencias-concluidas \
  --protocol sqs \
  --notification-endpoint arn:aws:sqs:$REGIAO:$CONTA:comprovantes \
  --attributes RawMessageDelivery=true

echo "Bucket S3 e tabela DynamoDB..."
awslocal s3 mb s3://iceibank-comprovantes
awslocal dynamodb create-table \
  --table-name comprovantes \
  --attribute-definitions AttributeName=txId,AttributeType=S \
  --key-schema AttributeName=txId,KeyType=HASH \
  --billing-mode PAY_PER_REQUEST

echo "Papel IAM e as duas funcoes Lambda (Java 17)..."
awslocal iam create-role \
  --role-name lambda-role \
  --assume-role-policy-document '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"lambda.amazonaws.com"},"Action":"sts:AssumeRole"}]}'

criar_funcao() {
  awslocal lambda create-function \
    --function-name "$1" \
    --runtime java17 \
    --handler "$PACOTE.$2::handleRequest" \
    --role $PAPEL \
    --zip-file $JAR \
    --timeout 30 \
    --memory-size 512 \
    --environment "Variables={BUCKET=iceibank-comprovantes,TABELA=comprovantes}"
  awslocal lambda wait function-active-v2 --function-name "$1"
}
criar_funcao gerar-comprovante GerarComprovante
criar_funcao consultar-comprovante ConsultarComprovante

awslocal lambda create-event-source-mapping \
  --function-name gerar-comprovante \
  --event-source-arn arn:aws:sqs:$REGIAO:$CONTA:comprovantes \
  --batch-size 5 \
  --function-response-types ReportBatchItemFailures

echo "API Gateway: GET /comprovantes/{txId} -> consultar-comprovante..."
# _custom_id_ fixa o id da API no LocalStack, para a URL nao mudar a cada reinicio
API=$(awslocal apigateway create-rest-api --name iceibank --tags _custom_id_=iceibank --query id --output text)
RAIZ=$(awslocal apigateway get-resources --rest-api-id "$API" --query 'items[0].id' --output text)
COLECAO=$(awslocal apigateway create-resource --rest-api-id "$API" --parent-id "$RAIZ" --path-part comprovantes --query id --output text)
ITEM=$(awslocal apigateway create-resource --rest-api-id "$API" --parent-id "$COLECAO" --path-part '{txId}' --query id --output text)
awslocal apigateway put-method --rest-api-id "$API" --resource-id "$ITEM" --http-method GET --authorization-type NONE
awslocal apigateway put-integration --rest-api-id "$API" --resource-id "$ITEM" --http-method GET \
  --type AWS_PROXY --integration-http-method POST \
  --uri arn:aws:apigateway:$REGIAO:lambda:path/2015-03-31/functions/arn:aws:lambda:$REGIAO:$CONTA:function:consultar-comprovante/invocations
awslocal apigateway create-deployment --rest-api-id "$API" --stage-name local

echo "Pronto. Consulta: http://localhost:4566/restapis/$API/local/_user_request_/comprovantes/<txId>"
